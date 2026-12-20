// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Optional passive receiver for an ALREADY-CONFIGURED local RTT TCP endpoint.
 * Does not configure RTT, discover target memory, start OpenOCD or send commands.
 */
public final class RttTcpReader {
    private RttTcpReader() {}
    public static final int MAX_BYTES = 4 * 1024 * 1024;
    public record Capture(long bytes, boolean peerClosed) {}
    /**
     * One decoder per text capture. TCP read boundaries are not character
     * boundaries. Keep only an incomplete UTF-8 suffix between callbacks.
     * Raw evidence is independent of this lossy text presentation.
     */
    public static final class Utf8Text implements Consumer<byte[]>, AutoCloseable {
        private final Consumer<String> text;
        private final java.nio.charset.CharsetDecoder decoder =
                java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE);
        private final java.nio.ByteBuffer input = java.nio.ByteBuffer.allocate(4096 + 4);
        private final java.nio.CharBuffer output = java.nio.CharBuffer.allocate(4096 + 4);
        private boolean closed;

        public Utf8Text(Consumer<String> text) {
            this.text = java.util.Objects.requireNonNull(text);
        }

        @Override public void accept(byte[] bytes) {
            if (closed) throw new IllegalStateException("RTT text decoder is closed");
            java.util.Objects.requireNonNull(bytes);
            int offset = 0;
            while (offset < bytes.length) {
                int count = Math.min(input.remaining(), bytes.length - offset);
                input.put(bytes, offset, count);
                offset += count;
                decode(false);
            }
        }

        private void emit() {
            output.flip();
            if (output.hasRemaining()) text.accept(output.toString());
            output.clear();
        }

        private void decode(boolean end) {
            input.flip();
            java.nio.charset.CoderResult result;
            do {
                result = decoder.decode(input, output, end);
                emit();
            } while (result.isOverflow());
            if (!result.isUnderflow()) throw new IllegalStateException("RTT UTF-8 decoder failed");
            input.compact();
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            // An incomplete final character is visibly replaced, not silently
            // dropped. All original bytes remain in the separate raw file.
            decode(true);
            java.nio.charset.CoderResult result;
            do {
                result = decoder.flush(output);
                emit();
            } while (result.isOverflow());
            if (!result.isUnderflow()) throw new IllegalStateException("RTT UTF-8 flush failed");
        }
    }

    public static Capture capture(int port, int seconds, Path output, BooleanSupplier cancelled,
            Consumer<byte[]> consumer) throws IOException {
        if (port < 1024 || port > 65535 || seconds < 1 || seconds > 3600
                || output == null || cancelled == null || consumer == null)
            throw new IllegalArgumentException("Invalid local RTT capture settings");
        if (cancelled.getAsBoolean()) throw new InterruptedIOException("RTT capture cancelled before connect.");
        if (Files.exists(output)) throw new java.nio.file.FileAlreadyExistsException(output.toString());
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            socket.setSoTimeout(250);
            try (var raw = Files.newOutputStream(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[4096];
                long total = 0;
                long deadline = System.nanoTime() + java.time.Duration.ofSeconds(seconds).toNanos();
                while (System.nanoTime() < deadline) {
                    if (cancelled.getAsBoolean()) throw new InterruptedIOException("RTT capture cancelled.");
                    int count;
                    try { count = socket.getInputStream().read(buffer); }
                    catch (SocketTimeoutException idle) { continue; }
                    if (count < 0) return new Capture(total, true);
                    if (count == 0) continue;
                    if (count > MAX_BYTES - total)
                        throw new IOException("RTT raw evidence exceeded bounded 4 MiB capture limit.");
                    raw.write(buffer, 0, count);
                    total += count;
                    consumer.accept(Arrays.copyOf(buffer, count));
                }
                return new Capture(total, false);
            }
        }
    }
}
