// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.ProcessRunner;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class ProcessLifecycleTests {
    private static final Path ROOT = Path.of(System.getProperty("user.dir"));
    private static List<String> command(String mode) {
        String suffix = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT)
                .contains("win") ? ".exe" : "";
        return List.of(Path.of(System.getProperty("java.home"), "bin", "java" + suffix).toString(),
                "-cp", Path.of(System.getProperty("java.class.path")).toAbsolutePath().toString(),
                "ProcessFixture", mode);
    }

    private static void check(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }

    private static final class BlockedOutput implements Consumer<String> {
        final AtomicLong pid = new AtomicLong();
        final AtomicBoolean interrupted = new AtomicBoolean();
        final CountDownLatch release = new CountDownLatch(1);

        @Override public void accept(String line) {
            pid.set(Long.parseLong(line));
            try { release.await(); }
            catch (InterruptedException stop) {
                interrupted.set(true);
                Thread.currentThread().interrupt();
            }
        }

        boolean parentExited() {
            return pid.get() != 0
                    && !ProcessHandle.of(pid.get()).map(ProcessHandle::isAlive).orElse(false);
        }
    }

    public static void main(String[] args) throws Exception {
        var runner = new ProcessRunner();
        // Hold the last output callback beyond process exit. Cancel only
        // after the direct child has exited and the drain has begun.
        var cancel = new BlockedOutput();
        var exitSeen = new AtomicLong();
        try {
            runner.run(command("own-pid"), ROOT, Duration.ofSeconds(10), () -> {
                if (!cancel.parentExited()) return false;
                long now = System.nanoTime();
                exitSeen.compareAndSet(0, now);
                return now - exitSeen.get() >= TimeUnit.MILLISECONDS.toNanos(250);
            }, cancel);
            throw new AssertionError("Cancellation during output drain returned success");
        } catch (InterruptedIOException expected) {
            check(cancel.parentExited() && cancel.interrupted.get(),
                    "drain cancellation interrupts blocked output callback");
        } finally { cancel.release.countDown(); }

        var timeout = new BlockedOutput();
        try {
            runner.run(command("own-pid"), ROOT, Duration.ofMillis(1500), () -> false, timeout);
            throw new AssertionError("Deadline during drain returned success");
        } catch (IOException expected) {
            check(expected.getMessage().contains("timed out") && timeout.parentExited()
                    && timeout.interrupted.get(), "drain respects overall timeout");
        } finally { timeout.release.countDown(); }

        var direct = new BlockedOutput();
        var failure = new AtomicReference<Throwable>();
        var preserved = new AtomicBoolean();
        Thread caller = new Thread(() -> {
            try { runner.run(command("own-pid"), ROOT, Duration.ofSeconds(10), () -> false, direct); }
            catch (Throwable ex) {
                failure.set(ex);
                preserved.set(Thread.currentThread().isInterrupted());
            }
        }, "lifecycle-test-caller");
        caller.start();
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!direct.parentExited() && caller.isAlive() && System.nanoTime() < deadline)
                Thread.sleep(20);
            check(direct.parentExited(), "short-lived child exited");
            caller.interrupt();
            caller.join(5000);
            check(!caller.isAlive() && failure.get() instanceof InterruptedException
                    && preserved.get() && direct.interrupted.get(),
                    "direct interruption preserves flag and stops output callback");
        } finally {
            direct.release.countDown();
            if (caller.isAlive()) { caller.interrupt(); caller.join(5000); }
        }

        try {
            runner.run(command("echo"), ROOT, Duration.ofSeconds(Long.MAX_VALUE), () -> false, line -> {});
            throw new AssertionError("Overflowing duration accepted");
        } catch (ArithmeticException expected) { }

        try {
            runner.run(command("own-pid"), ROOT, Duration.ofSeconds(10), () -> false,
                    line -> { throw new AssertionError("synthetic callback failure"); });
            throw new AssertionError("Callback Error silently accepted");
        } catch (IOException expected) {
            check(expected.getCause() instanceof AssertionError, "callback Error reported");
        }

        var stuck = new CountDownLatch(1);
        var entered = new AtomicBoolean();
        var callbackDone = new CountDownLatch(1);
        try {
            runner.run(command("own-pid"), ROOT, Duration.ofSeconds(10),
                    entered::get, line -> {
                        entered.set(true);
                        try {
                            while (true) {
                                try { stuck.await(); break; }
                                catch (InterruptedException ignored) { /* deliberately noncooperative fixture */ }
                            }
                        } finally { callbackDone.countDown(); }
                    });
            throw new AssertionError("Noncooperative callback returned success");
        } catch (InterruptedIOException expected) {
            check(java.util.Arrays.stream(expected.getSuppressed())
                    .anyMatch(ex -> ex.getMessage().contains("reader did not terminate")),
                    "primary cancellation retains incomplete cleanup diagnostics");
        } finally {
            stuck.countDown();
            check(callbackDone.await(5, TimeUnit.SECONDS), "test callback released");
        }

        var descendant = new AtomicLong();
        var observedAt = new AtomicLong();
        try {
            runner.run(command("child"), ROOT, Duration.ofSeconds(10),
                    () -> descendant.get() > 0 && System.nanoTime() - observedAt.get()
                            >= TimeUnit.MILLISECONDS.toNanos(300),
                    line -> {
                        if (line.startsWith("CHILD=")) {
                            observedAt.set(System.nanoTime());
                            descendant.set(Long.parseLong(line.substring(6)));
                        }
                    });
            throw new AssertionError("Running descendant cancellation returned success");
        } catch (InterruptedIOException expected) {
            check(descendant.get() > 0 && !ProcessHandle.of(descendant.get())
                    .map(ProcessHandle::isAlive).orElse(false),
                    "known live descendant terminated on cancellation");
        } finally {
            if (descendant.get() > 0) ProcessHandle.of(descendant.get())
                    .filter(ProcessHandle::isAlive).ifPresent(ProcessHandle::destroyForcibly);
        }

        var result = runner.run(command("unicode"), ROOT, Duration.ofSeconds(10), () -> false, line -> {});
        check(result.requireCompleteOutput().strip().equals("Ω"), "runner reusable after failure");
        System.out.println("ProcessLifecycleTests passed");
    }
}
