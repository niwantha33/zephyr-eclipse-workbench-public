// SPDX-License-Identifier: Apache-2.0
package zew.smoke;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import io.github.niwantha33.zew.core.OpenOcdThreadCheck.Region;

public final class OpenOcdMetadataSmoke {
    public static void run(org.osgi.framework.Bundle ui, Path fixture) throws Exception {
        var extractor = ui.loadClass("io.github.niwantha33.zew.ui.OpenOcdThreadMetadata");
        for (String file : List.of("thread-32.elf", "thread-64.elf")) {
            @SuppressWarnings("unchecked")
            var regions = (List<Region>) extractor.getMethod("read", Path.class).invoke(null, fixture.resolve(file));
            if (regions.size() != 3 || !regions.get(0).bytes().equals(List.of(4))
                    || regions.get(2).bytes().size() != 60 || regions.stream().anyMatch(r -> r.address() <= 0))
                throw new AssertionError("ELF metadata extraction: " + file);
            System.out.println("PASS thread metadata: static symbol bytes and target addresses from " + file);
            verifyFlashImage(ui, fixture, file, regions);
        }
        try {
            extractor.getMethod("read", Path.class).invoke(null, fixture.resolve(".zew-build/first/helper.o"));
            throw new AssertionError("ELF without Zephyr metadata accepted");
        } catch (java.lang.reflect.InvocationTargetException expected) {
            if (!(expected.getCause() instanceof java.io.IOException)) throw expected;
            System.out.println("PASS thread metadata: reject missing Zephyr symbols");
        }
        var commands = ui.loadClass("io.github.niwantha33.zew.ui.ZephyrDebugServicesFactory$OpenOcdCommands").getConstructor().newInstance();
        var context = org.eclipse.cdt.dsf.datamodel.IDMContext.class;
        var controlContext = ui.loadClass("org.eclipse.cdt.dsf.mi.service.command.MIControlDMContext")
                .getConstructor(String.class, String.class).newInstance("zew-smoke", "owned-openocd");
        var command = commands.getClass().getMethod("createMITargetSelect", context, String.class, String.class, boolean.class)
                .invoke(commands, controlContext, "127.0.0.1", "3333", false);
        String text = (String) command.getClass().getMethod("constructCommand").invoke(command);
        if (!text.contains("extended-remote") || !text.contains("127.0.0.1:3333")) throw new AssertionError(text);
        System.out.println("PASS thread metadata: native DSF OpenOCD connection uses extended-remote");
        verifyStackRecoveryGuard(ui);
        verifyFlashCompletion(ui);
        verifyFlashDebugConfigurations(ui);
        verifyFlashLeaseHandoff(ui);
        verifyUnexpectedServerExit(ui);
        final int cycles = 50;
        var baseline = liveCleanupWorkers();
        long started = System.nanoTime();
        int[] completed = new int[4];
        for (int cycle = 0; cycle < cycles; cycle++) {
            verifyDebugServerCleanup(ui, cycle);
            completed[cycle % completed.length]++;
        }
        // The per-cycle checks join the log pump and child tracker. Also
        // account for asynchronous cleanup workers across the entire run.
        // Only compare owned worker identities; unrelated JVM threads can vary.
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        var remaining = liveCleanupWorkers();
        remaining.removeAll(baseline);
        while (!remaining.isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(25);
            remaining = liveCleanupWorkers();
            remaining.removeAll(baseline);
        }
        if (!remaining.isEmpty())
            throw new AssertionError("New owned debug workers survived stress run: " + remaining);
        if (!java.util.Arrays.equals(completed, new int[] {13, 13, 12, 12}))
            throw new AssertionError("Incomplete lifecycle scenario coverage");
        System.out.println("PASS synthetic debug cleanup stress: " + cycles
                + "/" + cycles + " cycles in "
                + java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
                + " ms; scenarios " + java.util.Arrays.toString(completed)
                + "; no new live cleanup workers; no physical probe qualification");
    }
    private static java.util.Set<Thread> liveCleanupWorkers() {
        var result = new java.util.HashSet<Thread>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && switch (thread.getName()) {
                case "zew-owned-debugserver-stop", "zew-owned-debugserver-children",
                     "zew-owned-debugserver-output" -> true;
                default -> false;
            }) result.add(thread);
        }
        return result;
    }

    /** Installed production stack fallback policy, exercised without a target. */
    private static void verifyStackRecoveryGuard(org.osgi.framework.Bundle ui) throws Exception {
        var executionType = org.eclipse.cdt.dsf.mi.service.IMIExecutionDMContext.class;
        var runType = org.eclipse.cdt.dsf.debug.service.IRunControl.class;
        var guard = ui.loadClass("io.github.niwantha33.zew.ui.ZephyrStack")
                .getDeclaredMethod("recoverableFrameContext", String.class, executionType, runType,
                        org.eclipse.core.runtime.IStatus.class);
        guard.setAccessible(true);
        var session = new java.util.concurrent.atomic.AtomicReference<>("stack-smoke");
        var suspended = new java.util.concurrent.atomic.AtomicBoolean(true);
        var stepping = new java.util.concurrent.atomic.AtomicBoolean(false);
        var context = java.lang.reflect.Proxy.newProxyInstance(executionType.getClassLoader(),
                new Class<?>[] {executionType}, (proxy, method, args) -> switch (method.getName()) {
                    case "getSessionId" -> session.get();
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new AssertionError("Unexpected context method " + method.getName());
                });
        var run = java.lang.reflect.Proxy.newProxyInstance(runType.getClassLoader(),
                new Class<?>[] {runType}, (proxy, method, args) -> {
                    if (args == null || args.length != 1 || args[0] != context)
                        throw new AssertionError("Stack guard queried a different execution context");
                    return switch (method.getName()) {
                        case "isSuspended" -> suspended.get();
                        case "isStepping" -> stepping.get();
                        default -> throw new AssertionError("Unexpected run-control method " + method.getName());
                    };
                });
        var unavailable = new org.eclipse.core.runtime.Status(org.eclipse.core.runtime.IStatus.ERROR,
                "zew.editor.smoke", "Target not available.");
        if (!Boolean.TRUE.equals(guard.invoke(null, "stack-smoke", context, run, unavailable)))
            throw new AssertionError("Same suspended context must permit known cache recovery");
        // Exercise the same policy used again at asynchronous reply completion.
        suspended.set(false);
        if (Boolean.TRUE.equals(guard.invoke(null, "stack-smoke", context, run, unavailable)))
            throw new AssertionError("Running context cannot recover a frame");
        suspended.set(true);
        stepping.set(true);
        if (Boolean.TRUE.equals(guard.invoke(null, "stack-smoke", context, run, unavailable)))
            throw new AssertionError("Stepping context cannot recover a frame");
        stepping.set(false);
        session.set("foreign");
        if (Boolean.TRUE.equals(guard.invoke(null, "stack-smoke", context, run, unavailable)))
            throw new AssertionError("Foreign session cannot recover a frame");
        session.set("stack-smoke");
        if (Boolean.TRUE.equals(guard.invoke(null, "stack-smoke", context, null, unavailable))
                || Boolean.TRUE.equals(guard.invoke(null, "stack-smoke", null, run, unavailable)))
            throw new AssertionError("Missing service or context cannot recover a frame");
        var other = new org.eclipse.core.runtime.Status(org.eclipse.core.runtime.IStatus.ERROR,
                "zew.editor.smoke", "Unrelated failure: Target not available.");
        if (Boolean.TRUE.equals(guard.invoke(null, "stack-smoke", context, run, other)))
            throw new AssertionError("Unrelated errors must not enable cache recovery");
        if (!Boolean.TRUE.equals(guard.invoke(null, "stack-smoke", context, run, unavailable)))
            throw new AssertionError("Valid halted context can recover after state restoration");
        System.out.println("PASS stack recovery policy: exact error, session and suspended non-stepping state");
    }

    /** Exercise the real installed on-exit recovery with a local failing process. */
    private static void verifyUnexpectedServerExit(org.osgi.framework.Bundle ui) throws Exception {
        var guard = ui.loadClass("io.github.niwantha33.zew.ui.TargetOperationGuard");
        var acquire = guard.getDeclaredMethod("acquire", String.class);
        acquire.setAccessible(true);
        var serverClass = ui.loadClass("io.github.niwantha33.zew.ui.ZephyrNativeDebugDelegate$ManagedServer");
        var constructor = serverClass.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var onExit = serverClass.getDeclaredMethod("serverExited");
        onExit.setAccessible(true);
        var terminated = new java.util.concurrent.CountDownLatch(1);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var launch = (org.eclipse.debug.core.ILaunch) java.lang.reflect.Proxy.newProxyInstance(
                OpenOcdMetadataSmoke.class.getClassLoader(),
                new Class<?>[] {org.eclipse.debug.core.ILaunch.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "canTerminate" -> true;
                    case "terminate" -> { calls.incrementAndGet(); terminated.countDown(); yield null; }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "Synthetic failing server launch";
                    default -> null;
                });
        var lease = (AutoCloseable) acquire.invoke(null, "debugserver");
        Process process = null;
        AutoCloseable owned = null;
        var console = new org.eclipse.ui.console.MessageConsole("unexpected server exit smoke", null);
        try {
            process = new ProcessBuilder(System.getenv("ZEW_TEST_PYTHON"), "-u", "-c",
                    "import sys;sys.stdin.read(1);sys.exit(7)").start();
            owned = (AutoCloseable) constructor.newInstance(process, console.newMessageStream(),
                    lease, launch, 3333, "openocd", null);
            final var session = owned;
            var exit = process.onExit().thenAccept(exited -> {
                try { onExit.invoke(session); }
                catch (ReflectiveOperationException error) { throw new java.util.concurrent.CompletionException(error); }
            });
            process.getOutputStream().write(1);
            process.getOutputStream().flush();
            exit.get(5, java.util.concurrent.TimeUnit.SECONDS);
            if (process.exitValue() != 7 || !terminated.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    || calls.get() != 1)
                throw new AssertionError("Unexpected server exit did not terminate the associated launch");
            try (var retry = (AutoCloseable) acquire.invoke(null, "debugserver")) {
                System.out.println("PASS unexpected debugserver exit: associated launch terminated; retry lease available");
            }
        } finally {
            if (owned != null) owned.close();
            else lease.close();
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
            }
            console.destroy();
        }
    }

    private static void verifyDebugServerCleanup(org.osgi.framework.Bundle ui, int cycle) throws Exception {
        var guard = ui.loadClass("io.github.niwantha33.zew.ui.TargetOperationGuard");
        var acquire = guard.getDeclaredMethod("acquire", String.class); acquire.setAccessible(true);
        var serverClass = ui.loadClass("io.github.niwantha33.zew.ui.ZephyrNativeDebugDelegate$ManagedServer");
        var constructor = serverClass.getDeclaredConstructors()[0]; constructor.setAccessible(true);
        var lease = (AutoCloseable) acquire.invoke(null, "debugserver");
        var launch = new org.eclipse.debug.core.Launch(null, "debug", null);
        var console = new org.eclipse.ui.console.MessageConsole("owned server cleanup test", null);
        // The parent waits for a quiet child which owns a real TCP endpoint.
        // No log traffic is required for termination to discover that child.
        String child = "import socket,time;s=socket.socket();s.bind(('127.0.0.1',0));s.listen();"
                + "print('PORT',s.getsockname()[1],flush=True);time.sleep(30)";
        Process process = new ProcessBuilder(System.getenv("ZEW_TEST_PYTHON"), "-u", "-c",
                "import subprocess,sys;p=subprocess.Popen([sys.executable,'-u','-c',sys.argv[1]]);"
                        + "print('PID',p.pid,flush=True);p.wait()", child).start();
        Process unrelated = new ProcessBuilder(System.getenv("ZEW_TEST_PYTHON"), "-c", "import time;time.sleep(30)").start();
        AutoCloseable owned = null;
        ProcessHandle descendant = null;
        try {
            var lines = new java.io.BufferedReader(new java.io.InputStreamReader(process.getInputStream()));
            int port = 0;
            for (int i = 0; i < 2; i++) {
                String[] value = lines.readLine().split(" ");
                if (value[0].equals("PORT")) port = Integer.parseInt(value[1]);
                else if (value[0].equals("PID")) descendant = ProcessHandle.of(Long.parseLong(value[1])).orElseThrow();
            }
            if (port == 0 || descendant == null) throw new AssertionError("Owned server fixture did not start");
            owned = (AutoCloseable) constructor.newInstance(process, console.newMessageStream(), lease, launch, port, "openocd", null);
            var pump = serverClass.getDeclaredMethod("startLogPump");
            pump.setAccessible(true);
            pump.invoke(owned);
            var logThreadField = serverClass.getDeclaredField("logThread");
            var trackerField = serverClass.getDeclaredField("childTracker");
            logThreadField.setAccessible(true);
            trackerField.setAccessible(true);
            Thread logThread = (Thread) logThreadField.get(owned);
            Thread tracker = (Thread) trackerField.get(owned);
            if (logThread == null || tracker == null || !logThread.isAlive() || !tracker.isAlive())
                throw new AssertionError("Owned debug workers did not start");
            int scenario = cycle % 4;
            var listener = (org.eclipse.debug.core.ILaunchesListener2) owned;
            var foreignLaunch = new org.eclipse.debug.core.Launch(null, "debug", null);
            var foreign = new org.eclipse.debug.core.ILaunch[] {foreignLaunch};
            listener.launchesTerminated(foreign);
            listener.launchesRemoved(foreign);
            var scheduled = serverClass.getDeclaredField("closeScheduled");
            scheduled.setAccessible(true);
            if (((java.util.concurrent.atomic.AtomicBoolean) scheduled.get(owned)).get()
                    || !process.isAlive() || !descendant.isAlive())
                throw new AssertionError("Unrelated launch event scheduled owned-server cleanup");
            try (var unexpected = (AutoCloseable) acquire.invoke(null, "flash")) {
                throw new AssertionError("Unrelated launch event released active debug lease");
            } catch (java.lang.reflect.InvocationTargetException busy) {
                if (!(busy.getCause() instanceof java.io.IOException)) throw busy;
            }
            var matching = new org.eclipse.debug.core.ILaunch[] {foreignLaunch, launch};
            long start = System.nanoTime();
            if (scenario == 3) {
                // Startup failure may invoke synchronous cleanup with an
                // interrupt already pending, rather than an Eclipse callback.
                Thread.currentThread().interrupt();
                try {
                    owned.close();
                    if (!Thread.currentThread().isInterrupted())
                        throw new AssertionError("Cleanup swallowed launch interruption");
                    if (process.isAlive() || descendant.isAlive())
                        throw new AssertionError("Interrupted cleanup returned before owned process exit");
                } finally {
                    Thread.interrupted(); // isolate the synthetic fault from subsequent SWT tests
                }
            } else if (scenario == 1) listener.launchesRemoved(matching);
            else listener.launchesTerminated(matching);
            if (scenario == 2) {
                // Eclipse may report both callbacks for one launch.
                listener.launchesRemoved(matching);
                listener.launchesTerminated(matching);
            }
            if (scenario != 3 && System.nanoTime() - start > java.util.concurrent.TimeUnit.SECONDS.toNanos(1))
                throw new AssertionError("Terminate callback blocked Eclipse event dispatch");
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while ((process.isAlive() || descendant.isAlive()) && System.nanoTime() < deadline) Thread.sleep(50);
            if (process.isAlive() || descendant.isAlive()) throw new AssertionError("Owned server process tree survived termination");
            try (var available = new java.net.ServerSocket()) { available.bind(new java.net.InetSocketAddress("127.0.0.1", port)); }
            // Release is part of cleanup, and can happen just after process exit.
            AutoCloseable next = null;
            while (next == null && System.nanoTime() < deadline) {
                try { next = (AutoCloseable) acquire.invoke(null, "debugserver"); }
                catch (java.lang.reflect.InvocationTargetException busy) {
                    if (!(busy.getCause() instanceof java.io.IOException)) throw busy;
                    Thread.sleep(50);
                }
            }
            if (next == null) throw new AssertionError("Debug operation lease was not released");
            next.close();
            // The installed log pump must finish when the owned pipe closes;
            // the child tracker must stop instead of accumulating per launch.
            logThread.join(1000);
            tracker.join(1000);
            if (logThread.isAlive() || tracker.isAlive())
                throw new AssertionError("Owned debug worker survived cleanup cycle " + (cycle + 1));
            if (!unrelated.isAlive()) throw new AssertionError("Cleanup terminated an unrelated process");
            owned.close(); // repeat cleanup is harmless
            System.out.println("PASS debug lifecycle cycle " + (cycle + 1)
                    + ": unrelated launch ignored; owned stop/removal/interrupted cleanup reaps quiet child, releases TCP port and operation lease");
        } finally {
            unrelated.destroyForcibly();
            boolean unrelatedExited = unrelated.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
            if (owned != null) owned.close();
            else lease.close();
            if (descendant != null && descendant.isAlive()) descendant.destroyForcibly();
            if (process.isAlive()) process.destroyForcibly();
            console.destroy();
            if (!unrelatedExited) throw new AssertionError("Unrelated fixture did not exit during teardown");
        }
    }
    private static void verifyFlashDebugConfigurations(org.osgi.framework.Bundle ui) throws Exception {
        var project = org.eclipse.core.resources.ResourcesPlugin.getWorkspace().getRoot()
                .getProject("FlashDebugConfigurationSmoke");
        project.create(null); project.open(null);
        var method = ui.loadClass("io.github.niwantha33.zew.ui.ZephyrFlashShortcut")
                .getDeclaredMethod("configuration", org.eclipse.core.resources.IProject.class, boolean.class);
        method.setAccessible(true);
        org.eclipse.debug.core.ILaunchConfiguration combined = null, plain = null;
        try {
            combined = (org.eclipse.debug.core.ILaunchConfiguration) method.invoke(null, project, true);
            plain = (org.eclipse.debug.core.ILaunchConfiguration) method.invoke(null, project, false);
            String attribute = "io.github.niwantha33.zew.ui.launch.debugAfterFlash";
            if (combined.equals(plain) || !combined.getAttribute(attribute, false) || plain.getAttribute(attribute, false))
                throw new AssertionError("Flash-only and Flash+Debug configurations were mixed");
            if (!plain.equals(method.invoke(null, project, false)) || !combined.equals(method.invoke(null, project, true)))
                throw new AssertionError("Flash launch history did not preserve explicit workflow selection");
            System.out.println("PASS flash/debug: plain Flash remains separate from explicit Flash and Debug");
        } finally {
            if (combined != null) combined.delete();
            if (plain != null) plain.delete();
            project.delete(true, true, null);
        }
    }
    private static void verifyFlashLeaseHandoff(org.osgi.framework.Bundle ui) throws Exception {
        var guard = ui.loadClass("io.github.niwantha33.zew.ui.TargetOperationGuard");
        var acquire = guard.getDeclaredMethod("acquire", String.class); acquire.setAccessible(true);
        var lease = (AutoCloseable) acquire.invoke(null, "flash");
        var watch = ui.loadClass("io.github.niwantha33.zew.ui.ZephyrLaunchDelegate").getDeclaredMethod(
                "watchOwnedProcess", Process.class, lease.getClass(), boolean.class);
        watch.setAccessible(true);
        Process process = new ProcessBuilder(System.getenv("ZEW_TEST_PYTHON"), "-c", "pass").start();
        try {
            var completed = (java.util.concurrent.CompletableFuture<?>) watch.invoke(null, process, lease, true);
            completed.get(5, java.util.concurrent.TimeUnit.SECONDS);
            try (var next = (AutoCloseable) acquire.invoke(null, "debugserver")) {
                System.out.println("PASS flash/debug: completion follows programmer cleanup and physical lease release");
            }
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            lease.close();
        }
    }
    private static void verifyFlashCompletion(org.osgi.framework.Bundle ui) throws Exception {
        var await = ui.loadClass("io.github.niwantha33.zew.ui.ZephyrLaunchDelegate")
                .getDeclaredMethod("awaitFlash", Process.class, org.eclipse.core.runtime.IProgressMonitor.class);
        await.setAccessible(true);
        for (int code : List.of(0, 7)) {
            Process process = new ProcessBuilder(System.getenv("ZEW_TEST_PYTHON"), "-c", "import sys;sys.exit(" + code + ")").start();
            try {
                await.invoke(null, process, new org.eclipse.core.runtime.NullProgressMonitor());
                if (code != 0) throw new AssertionError("Programmer failure reported success");
            } catch (java.lang.reflect.InvocationTargetException failure) {
                if (code == 0 || !(failure.getCause() instanceof java.io.IOException)
                        || !failure.getCause().getMessage().contains("West exit 7")) throw failure;
            } finally { if (process.isAlive()) process.destroyForcibly(); }
        }
        Process waiting = new ProcessBuilder(System.getenv("ZEW_TEST_PYTHON"), "-c", "import time;time.sleep(10)").start();
        var monitor = new org.eclipse.core.runtime.NullProgressMonitor(); monitor.setCanceled(true);
        try {
            await.invoke(null, waiting, monitor);
            throw new AssertionError("Cancelled Flash reported success");
        } catch (java.lang.reflect.InvocationTargetException expected) {
            if (!(expected.getCause() instanceof java.io.InterruptedIOException)) throw expected;
        } finally { if (waiting.isAlive()) waiting.destroyForcibly(); }
        Process interrupted = new ProcessBuilder(System.getenv("ZEW_TEST_PYTHON"), "-c", "import time;time.sleep(10)").start();
        try {
            Thread.currentThread().interrupt();
            await.invoke(null, interrupted, new org.eclipse.core.runtime.NullProgressMonitor());
            throw new AssertionError("Interrupted Flash reported success");
        } catch (java.lang.reflect.InvocationTargetException expected) {
            if (!(expected.getCause() instanceof InterruptedException)) throw expected;
            Thread.interrupted();
            if (!interrupted.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("Interrupted programmer still running");
        } finally { Thread.interrupted(); if (interrupted.isAlive()) interrupted.destroyForcibly(); }
        System.out.println("PASS flash lifecycle: wait for success, propagate programmer failure, cancel and interrupt owned process");
    }
    private static void verifyFlashImage(org.osgi.framework.Bundle ui, Path fixture, String name, List<Region> regions) throws Exception {
        Path build = Files.createTempDirectory(fixture, "flash-metadata-");
        Path zephyr = Files.createDirectory(build.resolve("zephyr"));
        Path elf = Files.copy(fixture.resolve(name), zephyr.resolve("zephyr.elf"));
        Path hex = Files.copy(fixture.resolve(name.replace(".elf", ".hex")), zephyr.resolve("zephyr.hex"));
        Files.writeString(zephyr.resolve("runners.yaml"), "flash-runner: openocd\nconfig:\n  elf_file: zephyr.elf\n  hex_file: zephyr.hex\nargs:\n  openocd: []\n");
        Path script = build.resolve("openocd_flash_image.py");
        try (var source = ui.getEntry("tools/openocd_flash_image.py").openStream()) { Files.copy(source, script); }
        var command = new ArrayList<>(List.of(System.getenv("ZEW_TEST_PYTHON"), script.toString(), "--build", build.toString(), "--elf", elf.toString()));
        for (var region : regions) {
            var bytes = new StringBuilder();
            for (int b : region.bytes()) bytes.append(String.format("%02x", b));
            command.addAll(List.of("--region", Long.toHexString(region.address()) + ":" + bytes));
        }
        var runner = new io.github.niwantha33.zew.core.ProcessRunner();
        String output = runner.run(command, build, java.time.Duration.ofSeconds(20), () -> false, line -> {}).requireCompleteOutput();
        if (!output.contains("TYPE\thex")) throw new AssertionError(output);
        System.out.println("PASS flash image: compiler/objcopy HEX includes CDT-extracted " + name + " metadata");
        Files.writeString(hex, ":00000001FF\n");
        var invalid = runner.run(command, build, java.time.Duration.ofSeconds(20), () -> false, line -> {});
        if (invalid.exitCode() == 0 || !invalid.output().contains("omits ELF thread metadata")) throw new AssertionError(invalid.output());
        System.out.println("PASS flash image: declared HEX missing metadata is rejected before programming");
    }
}
