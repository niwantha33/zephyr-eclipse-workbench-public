// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Streams merged output while keeping cancellation and timeout independent of pipe reads. */
public final class ProcessRunner {
    private static final int MAX_CAPTURE = 2_000_000;
    private static final long CHILD_EXIT_GRACE_NANOS = TimeUnit.SECONDS.toNanos(1);
    private static final long OUTPUT_DRAIN_GRACE_NANOS = TimeUnit.SECONDS.toNanos(2);
    public record Result(int exitCode, String output, boolean truncated) {
        public String requireSuccess() throws IOException {
            if (exitCode != 0) {
                String detail = output.length() <= 4000 ? output : output.substring(output.length() - 4000);
                throw new IOException("Tool exited with code " + exitCode + ". See the Zephyr console."
                    + (detail.isBlank() ? "" : "\n" + detail.strip())
                    + (truncated ? "\nCaptured output was truncated; the console retains the full stream." : ""));
            }
            return output;
        }
        public String requireCompleteOutput() throws IOException {
            requireSuccess();
            if (truncated) throw new IOException("Tool output exceeded the capture limit; see the Zephyr console.");
            return output;
        }
    }

    public Result run(List<String> command, Path directory, Duration timeout,
            BooleanSupplier cancelled, Consumer<String> output) throws IOException, InterruptedException {
        return run(command, directory, timeout, cancelled, output, java.util.Map.of());
    }

    public Result run(List<String> command, Path directory, Duration timeout,
            BooleanSupplier cancelled, Consumer<String> output, java.util.Map<String, String> overrides) throws IOException, InterruptedException {
        if (command.isEmpty() || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("A command and positive timeout are required.");
        }
        // Validate the timeout before starting anything; Duration.toNanos()
        // can overflow for a caller-supplied duration.
        long budget = timeout.toNanos();
        long start = System.nanoTime();
        checkActive(cancelled, start, budget, timeout);
        var builder = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true);
        // Do not rely on shell activation. The selected venv supplies Python; prepend its Scripts/bin
        // directory so West and Python-installed helper executables resolve consistently.
        var environment = builder.environment();
        ProcessEnvironment.apply(environment, overrides);
        var pathKey = environment.keySet().stream().filter(k -> k.equalsIgnoreCase("PATH")).findFirst().orElse("PATH");
        var executableParent = Path.of(command.getFirst()).toAbsolutePath().getParent();
        if (overrides.keySet().stream().noneMatch(k -> k.equalsIgnoreCase("PATH")))
            environment.put(pathKey, executableParent + java.io.File.pathSeparator + environment.getOrDefault(pathKey, ""));
        environment.put("PYTHONUNBUFFERED", "1");
        environment.put("PYTHONIOENCODING", "utf-8");
        checkActive(cancelled, start, budget, timeout);
        var process = builder.start();
        var owned = new java.util.LinkedHashSet<ProcessHandle>();
        try {
            process.getOutputStream().close(); // No interactive input for this preview's commands.
        } catch (IOException failure) {
            try { terminate(process, owned); }
            catch (IOException | RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        var captured = new StringBuilder();
        var readFailure = new AtomicReference<IOException>();
        boolean[] truncated = {false};
        var reader = new Thread(() -> {
            try (var input = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                readBoundedLines(input, line -> {
                    output.accept(line);
                    // Capture a contiguous prefix. Still stream every complete
                    // line to scanners even after the retained prefix is full.
                    if (!truncated[0] && captured.length() + line.length() + 1 <= MAX_CAPTURE)
                        captured.append(line).append('\n');
                    else truncated[0] = true;
                });
            } catch (IOException error) { readFailure.set(error); }
            catch (RuntimeException | Error error) { readFailure.set(new IOException("Output handler failed.", error)); }
        }, "zew-process-output");
        reader.setDaemon(true);
        Throwable primary = null;
        try {
            reader.start();
            do {
                // Keep handles while the parent still exists. Once it exits,
                // descendants may be reparented and no longer discoverable.
                remember(process, owned);
                checkActive(cancelled, start, budget, timeout);
                if (readFailure.get() != null) throw readFailure.get();
            } while (!process.waitFor(50, TimeUnit.MILLISECONDS));
            checkActive(cancelled, start, budget, timeout);
            // The parent and a short-lived helper can finish asynchronously.
            // Retain known identities, but never discover children of an exited PID.
            long graceStart = System.nanoTime();
            while (true) {
                remember(process, owned);
                checkActive(cancelled, start, budget, timeout);
                if (readFailure.get() != null) throw readFailure.get();
                if (owned.isEmpty()) break;
                long now = System.nanoTime();
                if (now - graceStart >= CHILD_EXIT_GRACE_NANOS) {
                    throw new IOException("Tool exited while owned children were still running (PIDs: "
                            + owned.stream().map(ProcessHandle::pid).toList() + ").");
                }
                Thread.sleep(25);
            }
            long drainStart = System.nanoTime();
            while (reader.isAlive()) {
                checkActive(cancelled, start, budget, timeout);
                if (readFailure.get() != null) throw readFailure.get();
                if (System.nanoTime() - drainStart >= OUTPUT_DRAIN_GRACE_NANOS)
                    throw new IOException("Tool output did not close after exit.");
                reader.join(25);
            }
            // A cancellation or deadline may arrive while the last callback
            // completes. Never publish a successful result after that point.
            checkActive(cancelled, start, budget, timeout);
            if (readFailure.get() != null) throw readFailure.get();
            return new Result(process.exitValue(), captured.toString(), truncated[0]);
        } catch (InterruptedException stop) {
            primary = stop;
            Thread.currentThread().interrupt();
            throw stop;
        } catch (IOException | RuntimeException | Error failure) {
            primary = failure;
            throw failure;
        } finally {
            boolean interrupted = Thread.interrupted();
            IOException cleanup = null;
            try {
                // An output callback may be waiting independently of the
                // child pipe. Interrupt it on failure before cleanup.
                if (primary != null && reader.isAlive()) reader.interrupt();
                try { terminate(process, owned); }
                catch (IOException failure) { cleanup = failure; }
                catch (RuntimeException failure) { cleanup = new IOException("Tool cleanup failed.", failure); }
                interrupted |= Thread.interrupted();
                try { reader.join(2000); }
                catch (InterruptedException stop) { interrupted = true; }
                if (reader.isAlive()) {
                    var failure = new IOException("Tool output reader did not terminate during cleanup.");
                    if (cleanup == null) cleanup = failure;
                    else cleanup.addSuppressed(failure);
                    // Do not synchronously close a stream still owned by the
                    // reader. Its try-with-resources will close it on exit.
                } else {
                    try { process.getInputStream().close(); }
                    catch (IOException failure) {
                        if (cleanup == null) cleanup = failure;
                        else cleanup.addSuppressed(failure);
                    }
                }
                if (cleanup != null) {
                    if (primary != null) primary.addSuppressed(cleanup);
                    else throw cleanup;
                }
                if (primary == null) {
                    if (interrupted) throw new InterruptedException("Operation interrupted during cleanup.");
                    checkActive(cancelled, start, budget, timeout);
                }
            } finally {
                if (interrupted) Thread.currentThread().interrupt();
            }
        }
    }

    private static void checkActive(BooleanSupplier cancelled, long start, long budget,
            Duration timeout) throws IOException, InterruptedException {
        if (Thread.currentThread().isInterrupted())
            throw new InterruptedException("Operation interrupted.");
        if (cancelled.getAsBoolean()) throw new InterruptedIOException("Operation cancelled.");
        if (System.nanoTime() - start >= budget)
            throw new IOException("Tool timed out after " + timeout + ".");
    }

    /** Preserve readLine's LF, CRLF, CR and final unterminated-line semantics,
     * but reject an over-limit logical line before allocating an unbounded
     * String. Splitting would mislead line-oriented protocol/command scanners.
     */
    private static void readBoundedLines(BufferedReader input, Consumer<String> output)
            throws IOException {
        char[] chunk = new char[8192];
        var line = new StringBuilder();
        boolean afterCr = false;
        for (int n; (n = input.read(chunk)) != -1;) {
            for (int i = 0; i < n; i++) {
                char ch = chunk[i];
                if (afterCr) {
                    afterCr = false;
                    if (ch == '\n') continue;
                }
                if (ch == '\n' || ch == '\r') {
                    output.accept(line.toString());
                    line.setLength(0);
                    afterCr = ch == '\r';
                } else {
                    // Reserve one character for the normalized newline.
                    if (line.length() >= MAX_CAPTURE - 1)
                        throw new IOException("Tool output line exceeded the capture limit.");
                    line.append(ch);
                }
            }
        }
        if (!line.isEmpty()) output.accept(line.toString());
    }

    private static void remember(Process process, java.util.Set<ProcessHandle> owned) {
        owned.removeIf(child -> !child.isAlive());
        // Windows parent PIDs can outlive the parent process as identifiers in
        // process snapshots. Discover only from a live, verified identity.
        var pending = new java.util.ArrayDeque<ProcessHandle>(owned);
        if (process.isAlive()) pending.add(process.toHandle());
        var visited = new java.util.HashSet<ProcessHandle>();
        while (!pending.isEmpty()) {
            var parent = pending.removeFirst();
            if (!visited.add(parent) || !parent.isAlive()) continue;
            var parentStart = parent.info().startInstant();
            if (parentStart.isEmpty()) continue;
            var children = parent.children().toList();
            if (!parent.isAlive()) continue;
            for (var child : children) {
                if (child.pid() == process.pid() || child.pid() == ProcessHandle.current().pid()
                        || !child.isAlive()) continue;
                var childStart = child.info().startInstant();
                if (childStart.isEmpty() || childStart.get().isBefore(parentStart.get())
                        || child.parent().filter(parent::equals).isEmpty()) continue;
                if (owned.add(child)) pending.add(child);
            }
        }
        owned.removeIf(child -> !child.isAlive());
    }

    private static void terminate(Process process, java.util.Set<ProcessHandle> owned) throws IOException {
        boolean interrupted = Thread.interrupted();
        try {
            remember(process, owned);
            for (var child : owned) if (child.isAlive()) child.destroy();
            // Allow the parent to reap its children before stopping it.
            try { if (!owned.isEmpty()) process.waitFor(300, TimeUnit.MILLISECONDS); }
            catch (InterruptedException stop) { interrupted = true; }
            remember(process, owned);
            for (var child : owned) if (child.isAlive()) child.destroyForcibly();
            if (process.isAlive()) process.destroy();
            try { process.waitFor(300, TimeUnit.MILLISECONDS); }
            catch (InterruptedException stop) { interrupted = true; }
            if (process.isAlive()) process.destroyForcibly();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while ((process.isAlive() || owned.stream().anyMatch(ProcessHandle::isAlive))
                    && System.nanoTime() < deadline) {
                try { Thread.sleep(25); }
                catch (InterruptedException stop) { interrupted = true; }
            }
            var survivors = new java.util.ArrayList<Long>();
            if (process.isAlive()) survivors.add(process.pid());
            owned.stream().filter(ProcessHandle::isAlive).map(ProcessHandle::pid).forEach(survivors::add);
            if (!survivors.isEmpty())
                throw new IOException("Tool cleanup incomplete; known live PIDs: " + survivors);
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
