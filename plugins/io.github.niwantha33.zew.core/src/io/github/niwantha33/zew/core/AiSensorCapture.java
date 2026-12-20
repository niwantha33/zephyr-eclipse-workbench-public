// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Explicit local sensor bridge protocol; no device discovery, remote listening or flash. */
public final class AiSensorCapture {
    private AiSensorCapture() {}
    public record Config(int port, int inputs, int samples, int timeoutSeconds,
                         String session, String split, String label) {
        public Config {
            if (port < 1024 || port > 65535 || inputs < 1 || inputs > 16
                    || samples < 1 || samples > AiDataset.MAX_ROWS || timeoutSeconds < 1
                    || timeoutSeconds > 120 || !AiDataset.identifier(session)
                    || !AiDataset.identifier(label) || !java.util.List.of("train","validation").contains(split))
                throw new IllegalArgumentException("Invalid bounded capture configuration.");
        }
    }
    public static AiDataset capture(Config config, BooleanSupplier cancelled) throws IOException {
        return capture(config,cancelled,sample->{});
    }
    public static AiDataset capture(Config config, BooleanSupplier cancelled,
                                    Consumer<AiDataset.Sample> observer) throws IOException {
        // Explicit IPv4 loopback. Never bind a LAN interface or enable socket reuse.
        try (DatagramSocket socket = new DatagramSocket(null)) {
            socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), config.port()));
            return receive(socket, config, cancelled,observer);
        }
    }
    // Package-private for test socket readiness without sleeps.
    static AiDataset receive(DatagramSocket socket, Config c, BooleanSupplier cancelled) throws IOException {
        return receive(socket,c,cancelled,sample->{});
    }
    static AiDataset receive(DatagramSocket socket, Config c, BooleanSupplier cancelled,
                             Consumer<AiDataset.Sample> observer) throws IOException {
        if (!socket.isBound() || !socket.getLocalAddress().isLoopbackAddress())
            throw new IllegalArgumentException("Loopback capture socket required.");
        socket.setSoTimeout(200);
        long start = System.nanoTime();
        StringBuilder data = new StringBuilder(AiDataset.header(c.inputs())).append('\n');
        int count = 0;
        long previous = -1;
        while (count < c.samples()) {
            if (cancelled.getAsBoolean()) throw new CancellationException("Capture cancelled.");
            if (System.nanoTime()-start >= c.timeoutSeconds()*1_000_000_000L)
                throw new IOException("Capture timed out before all samples arrived.");
            byte[] buffer = new byte[257];
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try { socket.receive(packet); }
            catch (SocketTimeoutException timeout) { continue; }
            if (cancelled.getAsBoolean()) throw new CancellationException("Capture cancelled.");
            if (System.nanoTime()-start >= c.timeoutSeconds()*1_000_000_000L)
                throw new IOException("Capture deadline exceeded.");
            if (!packet.getAddress().isLoopbackAddress() || packet.getLength() > 256)
                throw new IOException("Unexpected sensor packet source or size.");
            String text = StandardCharsets.UTF_8.newDecoder().decode(
                    ByteBuffer.wrap(buffer, 0, packet.getLength())).toString();
            String[] f = text.split(",", 4);
            if (f.length != 4 || !f[0].equals("ZEWAI1")
                    || !f[1].equals(Integer.toString(count)) || !f[2].matches("0|[1-9][0-9]{0,17}"))
                throw new IOException("Invalid, missing or out-of-order sensor packet.");
            long timestamp = Long.parseLong(f[2]);
            if (timestamp <= previous) throw new IOException("Sensor timestamps must increase.");
            int[] x = AiDataset.features(f[3], c.inputs());
            data.append(c.session()).append(',').append(c.split()).append(',').append(timestamp)
                    .append(',').append(c.label()).append(',').append(AiDataset.csv(x)).append('\n');
            observer.accept(new AiDataset.Sample(c.session(),c.split(),timestamp,c.label(),x));
            previous = timestamp;
            count++;
        }
        return AiDataset.parse(data.toString().getBytes(StandardCharsets.UTF_8));
    }
}
