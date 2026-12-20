// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.RttTcpReader;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class RttTcpReaderTests {
    private static void yes(boolean ok) { if (!ok) throw new AssertionError(); }
    private static void verifyTextDecoder() {
        var utf8 = java.nio.charset.StandardCharsets.UTF_8;
        String expected = "ASCII \u00E9 \u20AC \uD83D\uDE80\n";
        byte[] encoded = expected.getBytes(utf8);
        // Exercise every possible split, independent of TCP coalescing.
        for (int split = 0; split <= encoded.length; split++) {
            var text = new StringBuilder();
            try (var decoder = new RttTcpReader.Utf8Text(text::append)) {
                decoder.accept(java.util.Arrays.copyOfRange(encoded, 0, split));
                decoder.accept(java.util.Arrays.copyOfRange(encoded, split, encoded.length));
            }
            yes(expected.contentEquals(text));
        }
        var text = new StringBuilder();
        try (var decoder = new RttTcpReader.Utf8Text(text::append)) {
            for (byte value : encoded) decoder.accept(new byte[] {value});
            yes(expected.contentEquals(text));
        }
        text.setLength(0);
        String large = expected.repeat(1000);
        try (var decoder = new RttTcpReader.Utf8Text(text::append)) {
            decoder.accept(large.getBytes(utf8));
        }
        yes(large.contentEquals(text));
        text.setLength(0);
        try (var decoder = new RttTcpReader.Utf8Text(text::append)) {
            decoder.accept(new byte[] {(byte) 0xFF, 'X', (byte) 0xE2});
            yes("\uFFFDX".contentEquals(text));
            decoder.accept(new byte[] {(byte) 0x82});
            yes("\uFFFDX".contentEquals(text));
        }
        yes("\uFFFDX\uFFFD".contentEquals(text));
        var next = new StringBuilder();
        var decoder = new RttTcpReader.Utf8Text(next::append);
        decoder.accept(new byte[] {'Y'});
        decoder.close();
        decoder.close();
        yes("Y".contentEquals(next));
        try {
            decoder.accept(new byte[] {'Z'});
            throw new AssertionError("closed decoder accepted data");
        } catch (IllegalStateException expectedClosed) { /* no cross-capture state */ }
    }

    public static void main(String[] args) throws Exception {
        verifyTextDecoder();
        try { RttTcpReader.capture(80, 2, null, () -> false, b -> {}); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { /* nonlocal/reserved ports rejected */ }
        var evidence = Files.createTempFile("zew-rtt-", ".bin");
        Files.delete(evidence);
        try (var server = new ServerSocket(0); var pool = Executors.newSingleThreadExecutor()) {
            var served = pool.submit(() -> {
                try (var peer = server.accept()) {
                    peer.getOutputStream().write(new byte[] {65, 0, 66, (byte) 255});
                    peer.getOutputStream().flush();
                } catch (IOException error) { throw new RuntimeException(error); }
            });
            AtomicInteger count = new AtomicInteger();
            var displayed = new StringBuilder();
            RttTcpReader.Capture capture;
            try (var decoder = new RttTcpReader.Utf8Text(displayed::append)) {
                capture = RttTcpReader.capture(server.getLocalPort(), 3, evidence, () -> false,
                        bytes -> {
                            count.addAndGet(bytes.length);
                            decoder.accept(bytes);
                        });
            }
            yes("A\u0000B\uFFFD".contentEquals(displayed));
            served.get(5, TimeUnit.SECONDS);
            yes(capture.bytes() == 4 && capture.peerClosed() && count.get() == 4);
            yes(java.util.Arrays.equals(Files.readAllBytes(evidence),
                    new byte[] {65, 0, 66, (byte) 255}));
            try { RttTcpReader.capture(server.getLocalPort(), 1, evidence, () -> false, b -> {});
                throw new AssertionError("existing output overwritten");
            } catch (IOException expected) { /* refused or exclusive output, never overwrite */ }
            try { RttTcpReader.capture(server.getLocalPort(), 1, evidence, () -> true, b -> {});
                throw new AssertionError("cancel ignored");
            } catch (java.io.InterruptedIOException expected) { /* cancelled before connect */ }
        } finally { Files.deleteIfExists(evidence); }
        System.out.println("RttTcpReaderTests PASS");
    }
}
