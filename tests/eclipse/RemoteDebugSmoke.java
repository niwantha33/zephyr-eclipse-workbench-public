// SPDX-License-Identifier: Apache-2.0
package zew.smoke;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.eclipse.cdt.debug.core.ICDTLaunchConfigurationConstants;
import org.eclipse.cdt.dsf.concurrent.*;
import org.eclipse.cdt.dsf.datamodel.*;
import org.eclipse.cdt.dsf.debug.service.*;
import org.eclipse.cdt.dsf.debug.service.IRunControl.*;
import org.eclipse.cdt.dsf.gdb.IGDBLaunchConfigurationConstants;
import org.eclipse.cdt.dsf.gdb.launching.GdbLaunch;
import org.eclipse.cdt.dsf.gdb.service.command.IGDBControl;
import org.eclipse.cdt.dsf.service.*;
import org.eclipse.core.runtime.*;
import org.eclipse.debug.core.*;
import org.osgi.framework.FrameworkUtil;

/** Live DSF test: discover threads created after connection, fetch frames, then resume and pause. */
public final class RemoteDebugSmoke {
    private static <T> T ask(DsfSession session, Consumer<DataRequestMonitor<T>> request) throws Exception {
        Query<T> query = new Query<>() {
            @Override protected void execute(DataRequestMonitor<T> result) {
                try { request.accept(result); }
                catch (Throwable error) { result.done(new Status(IStatus.ERROR, "zew.editor.smoke", "DSF request failed", error)); }
            }
        };
        session.getExecutor().execute(query);
        return query.get(10, TimeUnit.SECONDS);
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        System.out.println("PASS live DSF: " + message);
    }
    private static boolean suspended(DsfSession session, DsfServicesTracker services, IExecutionDMContext context) throws Exception {
        return RemoteDebugSmoke.<Boolean>ask(session, result -> {
            result.setData(services.getService(IRunControl.class).isSuspended(context)); result.done();
        });
    }
    private static void awaitState(DsfSession session, DsfServicesTracker services, IExecutionDMContext context, boolean state) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (suspended(session, services, context) != state) {
            if (System.nanoTime() >= deadline)
                throw new AssertionError("DSF execution context did not become "
                        + (state ? "suspended" : "running") + ": " + context);
            Thread.sleep(50);
        }
    }
    /** Read only an address resolved from the owned test inferior's RAM symbol. */
    private static org.eclipse.cdt.core.IAddress verifyFixtureMemory(DsfSession session,
            DsfServicesTracker tracker, IExecutionDMContext thread, int changedByte) throws Exception {
        awaitState(session, tracker, thread, true);
        IStack.IFrameDMContext[] frames = ask(session, result ->
                tracker.getService(IStack.class).getFrames(thread, 0, 0, result));
        check(frames.length > 0 && session.getId().equals(frames[0].getSessionId()),
                "selected session supplies a suspended frame for memory inspection");
        var memoryContext = DMContexts.getAncestorOfType(frames[0], IMemory.IMemoryDMContext.class);
        var container = DMContexts.getAncestorOfType(frames[0], IContainerDMContext.class);
        check(memoryContext != null && container != null
                && session.getId().equals(memoryContext.getSessionId())
                && session.getId().equals(container.getSessionId())
                && memoryContext.equals(DMContexts.getAncestorOfType(container, IMemory.IMemoryDMContext.class)),
                "native memory context belongs to the selected inferior and existing debug session");
        awaitState(session, tracker, container, true);
        // This independent launch preserves normal MI thread notifications.
        // Use the actual suspended frame for symbol resolution and the
        // matching inferior for the memory read, as the native UI does.
        // Do not bypass a failed read, mutate caches or use a guessed address.
        IExpressions.IExpressionDMAddress location = ask(session, result -> {
            var expressions = tracker.getService(IExpressions.class);
            expressions.getExpressionAddressData(
                    expressions.createExpression(frames[0], "zew_memory_probe[0]"), result);
        });
        check(location != null && location.getAddress() != null
                && location.getAddress() != IExpressions.IExpressionDMLocation.INVALID_ADDRESS
                && location.getAddress().getValue().signum() > 0 && location.getSize() == 1,
                "GDB resolves the first byte of the test RAM array");
        org.eclipse.debug.core.model.MemoryByte[] bytes = ask(session, result ->
                tracker.getService(IMemory.class).getMemory(
                        memoryContext, location.getAddress(), 0, 1, 4, result));
        int[] expected = {0x12, 0x00, changedByte, 0xFF};
        check(bytes != null && bytes.length == expected.length,
                "native DSF returns exactly four requested RAM bytes");
        for (int i = 0; i < expected.length; i++) {
            check(bytes[i] != null && bytes[i].isReadable()
                    && Byte.toUnsignedInt(bytes[i].getValue()) == expected[i],
                    "readable RAM byte " + i + " matches 0x" + Integer.toHexString(expected[i]));
        }
        check(suspended(session, tracker, thread) && suspended(session, tracker, container),
                "memory read does not resume the inferior");
        return location.getAddress();
    }

    /**
     * Eclipse's launch termination and workspace launch-resource updates can
     * finish on different threads. Delete a test configuration only after the
     * terminated session has been observed, using a workspace scheduling rule
     * and a bounded retry. Never hide a real, persistent resource leak.
     */
    private static void deleteTestConfiguration(ILaunchConfiguration configuration) throws Exception {
        org.eclipse.core.runtime.CoreException last = null;
        var workspace = org.eclipse.core.resources.ResourcesPlugin.getWorkspace();
        for (int attempt = 0; attempt < 5; attempt++) {
            if (!configuration.exists()) return; // Already removed by Eclipse.
            try {
                workspace.run(monitor -> {
                    if (configuration.exists()) configuration.delete();
                }, workspace.getRoot(), org.eclipse.core.resources.IWorkspace.AVOID_UPDATE,
                        new NullProgressMonitor());
                if (!configuration.exists()) return;
            } catch (org.eclipse.core.runtime.CoreException error) {
                last = error;
                if (!configuration.exists()) return;
            }
            Thread.sleep(100L * (attempt + 1));
        }
        throw new IllegalStateException(
                "Test launch configuration still exists after bounded Eclipse workspace cleanup", last);
    }

    private static ILaunchConfiguration fixtureConfiguration(Path fixture, String port,
            String gdb, String name) throws Exception {
        var manager = DebugPlugin.getDefault().getLaunchManager();
        var type = manager.getLaunchConfigurationType("zew.editor.smoke.remote");
        check(type != null, "test-only remote GDB launch type registered");
        var working = type.newInstance(null, manager.generateLaunchConfigurationName(name));
        working.setAttribute(ICDTLaunchConfigurationConstants.ATTR_PROJECT_NAME, "HelloZephyrEditorSmoke");
        // Exercise register-explorer fallback when no DSF frame was clicked in Debug.
        working.setAttribute("io.github.niwantha33.zew.ui.launch.project", "HelloZephyrEditorSmoke");
        working.setAttribute(ICDTLaunchConfigurationConstants.ATTR_PROGRAM_NAME, fixture.resolve("remote-threads").toString());
        working.setAttribute(ICDTLaunchConfigurationConstants.ATTR_BUILD_BEFORE_LAUNCH, ICDTLaunchConfigurationConstants.BUILD_BEFORE_LAUNCH_DISABLED);
        working.setAttribute(ICDTLaunchConfigurationConstants.ATTR_DEBUGGER_START_MODE, IGDBLaunchConfigurationConstants.DEBUGGER_MODE_REMOTE);
        working.setAttribute(ICDTLaunchConfigurationConstants.ATTR_DEBUGGER_STOP_AT_MAIN, true);
        working.setAttribute(ICDTLaunchConfigurationConstants.ATTR_DEBUGGER_STOP_AT_MAIN_SYMBOL, "zew_first_stop");
        working.setAttribute(IGDBLaunchConfigurationConstants.ATTR_DEBUG_NAME, gdb);
        working.setAttribute(IGDBLaunchConfigurationConstants.ATTR_REMOTE_TCP, true);
        working.setAttribute(IGDBLaunchConfigurationConstants.ATTR_HOST, "127.0.0.1");
        working.setAttribute(IGDBLaunchConfigurationConstants.ATTR_PORT, port);
        // Reproduce an old saved configuration. The real product settings must migrate it.
        working.setAttribute(IGDBLaunchConfigurationConstants.ATTR_DEBUGGER_UPDATE_THREADLIST_ON_SUSPEND, false);
        working.setAttribute("zew.test.compilationRoot", System.getProperty("zew.remote.compilationRoot", ""));
        working.setAttribute("zew.test.sourceRoot", fixture.toString());
        return working.doSave();
    }

    /**
     * Separate owned inferior with normal MI notifications. The missing-thread
     * relay intentionally stresses CDT caches in run(); it is not a baseline
     * for the native expression and memory services.
     */
    private static void verifyNativeMemory(Path fixture) throws Exception {
        String port = System.getProperty("zew.memory.port", "");
        String gdb = System.getProperty("zew.memory.gdb", "");
        check(!port.isBlank() && !gdb.isBlank(), "memory smoke requires its own normal GDB server");
        var configuration = fixtureConfiguration(fixture, port, gdb, "Native memory reliability smoke");
        GdbLaunch launch = null;
        DsfServicesTracker services = null;
        org.eclipse.cdt.debug.core.model.ICLineBreakpoint breakpoint = null;
        boolean breakpointsWereEnabled = DebugPlugin.getDefault().getBreakpointManager().isEnabled();
        try {
            DebugPlugin.getDefault().getBreakpointManager().setEnabled(true);
            launch = (GdbLaunch) configuration.launch("debug", new NullProgressMonitor());
            var session = launch.getSession();
            services = new DsfServicesTracker(FrameworkUtil.getBundle(RemoteDebugSmoke.class)
                    .getBundleContext(), session.getId());
            final var tracker = services;
            IDMContext[] containers = ask(session, result -> {
                var control = tracker.getService(IGDBControl.class);
                tracker.getService(IProcesses.class).getProcessesBeingDebugged(control.getContext(), result);
            });
            check(containers.length == 1 && containers[0] instanceof IContainerDMContext,
                    "memory smoke has one owned inferior");
            var container = (IContainerDMContext) containers[0];
            awaitState(session, tracker, container, true);
            IExecutionDMContext[] threads = ask(session, result ->
                    tracker.getService(IRunControl.class).getExecutionContexts(container, result));
            check(threads.length == 1, "memory smoke has one initial thread");
            var initial = verifyFixtureMemory(session, tracker, threads[0], 0xA5);
            var source = org.eclipse.core.resources.ResourcesPlugin.getWorkspace().getRoot()
                    .getProject("HelloZephyrEditorSmoke").getFile("src/remote_threads.c");
            var lines = java.nio.file.Files.readAllLines(source.getLocation().toFile().toPath());
            int line = 0;
            for (int i = 0; i < lines.size(); i++)
                if (lines.get(i).contains("ZEW_STEP_START")) line = i + 1;
            check(line > 0, "memory smoke has the second executable breakpoint");
            breakpoint = org.eclipse.cdt.debug.core.CDIDebugModel.createLineBreakpoint(
                    source.getLocation().toOSString(), source,
                    org.eclipse.cdt.debug.core.model.ICBreakpointType.REGULAR, line, true, 0, "", true);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!breakpoint.isInstalled() && System.nanoTime() < deadline) Thread.sleep(25);
            check(breakpoint.isInstalled(), "memory smoke second breakpoint installed");
            RemoteDebugSmoke.<Object>ask(session, result -> tracker.getService(IRunControl.class).resume(container,
                    new RequestMonitor(session.getExecutor(), result) {
                        @Override protected void handleSuccess() { result.done(); }
                    }));
            awaitState(session, tracker, container, false);
            awaitState(session, tracker, container, true);
            // The original main thread owns the fixture's second breakpoint.
            // Resolve the refreshed context from this inferior, not another launch.
            final var firstThread = threads[0];
            IExecutionDMContext[] refreshed = ask(session, result ->
                    tracker.getService(IRunControl.class).getExecutionContexts(container, result));
            var sameThread = java.util.Arrays.stream(refreshed).filter(firstThread::equals)
                    .findFirst().orElseThrow(() -> new AssertionError("Memory fixture main thread missing after resume"));
            awaitState(session, tracker, sameThread, true);
            IStack.IFrameDMContext[] frames = ask(session, result ->
                    tracker.getService(IStack.class).getFrames(sameThread, 0, 0, result));
            check(frames.length > 0, "memory smoke second stack is available");
            IStack.IFrameDMData frame = ask(session, result ->
                    tracker.getService(IStack.class).getFrameData(frames[0], result));
            check("zew_second_stop".equals(frame.getFunction()) && frame.getLine() == line,
                    "memory smoke reached exact second breakpoint");
            var updated = verifyFixtureMemory(session, tracker, sameThread, 0x5A);
            check(initial.getValue().equals(updated.getValue()),
                    "same RAM symbol address after resume and breakpoint; fresh bytes observed");
        } finally {
            if (breakpoint != null) breakpoint.delete();
            DebugPlugin.getDefault().getBreakpointManager().setEnabled(breakpointsWereEnabled);
            if (services != null) services.dispose();
            if (launch != null && launch.canTerminate()) {
                var session = launch.getSession();
                launch.terminate();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while ((DsfSession.isSessionActive(session.getId()) || !launch.isTerminated())
                        && System.nanoTime() < deadline) Thread.sleep(50);
                check(!DsfSession.isSessionActive(session.getId()) && launch.isTerminated(),
                        "owned memory smoke session terminates");
            }
            deleteTestConfiguration(configuration);
            org.eclipse.core.resources.ResourcesPlugin.getWorkspace().save(true, new NullProgressMonitor());
        }
    }

    public static void run(Path fixture) throws Exception {
        if (!Boolean.getBoolean("zew.remote.terminateRunning")) verifyNativeMemory(fixture);
        String port = System.getProperty("zew.remote.port", "");
        if (port.isBlank()) throw new AssertionError("Native smoke requires an owned GDB server");
        var configuration = fixtureConfiguration(fixture, port,
                System.getProperty("zew.remote.gdb"), "Remote thread reliability smoke");
        GdbLaunch launch = null;
        DsfServicesTracker services = null;
        org.eclipse.cdt.debug.core.model.ICLineBreakpoint workspaceBreakpoint = null;
        boolean breakpointsWereEnabled = DebugPlugin.getDefault().getBreakpointManager().isEnabled();
        try {
            DebugPlugin.getDefault().getBreakpointManager().setEnabled(true);
            launch = (GdbLaunch) configuration.launch("debug", new NullProgressMonitor());
            check(launch.getLaunchConfiguration().getAttribute(IGDBLaunchConfigurationConstants.ATTR_DEBUGGER_UPDATE_THREADLIST_ON_SUSPEND, false),
                    "saved launch now refreshes threads at every halt");
            var session = launch.getSession();
            // An SVD explorer without a project must NOT bind an unrelated native GDB
            // session, even if it is unique. A matching named project may resolve
            // the session without a selected Debug frame, but not without SoC evidence
            // for real MMIO access.
            var viewType = Platform.getBundle("io.github.niwantha33.zew.ui")
                    .loadClass("io.github.niwantha33.zew.ui.SocRegistersView");
            var registerView = viewType.getConstructor().newInstance();
            var resolveLaunch = viewType.getDeclaredMethod("uniqueZephyrLaunch");
            resolveLaunch.setAccessible(true);
            check(resolveLaunch.invoke(registerView) == null,
                    "register explorer refuses unique GDB fallback without a verified project");
            var projectField = viewType.getDeclaredField("selectedProjectName");
            projectField.setAccessible(true);
            projectField.set(registerView, "DifferentTarget");
            check(resolveLaunch.invoke(registerView) == null,
                    "register explorer rejects mismatched SoC project sessions");
            projectField.set(registerView, "HelloZephyrEditorSmoke");
            check(resolveLaunch.invoke(registerView) == launch,
                    "register explorer matches the loaded SVD's project to the native session");
            services = new DsfServicesTracker(FrameworkUtil.getBundle(RemoteDebugSmoke.class).getBundleContext(), session.getId());
            final var tracker = services;
            IDMContext[] containers = ask(session, result -> {
                var control = tracker.getService(IGDBControl.class);
                tracker.getService(IProcesses.class).getProcessesBeingDebugged(control.getContext(), result);
            });
            check(containers.length == 1 && containers[0] instanceof IContainerDMContext, "native remote process is available");
            var container = (IContainerDMContext) containers[0];
            awaitState(session, tracker, container, true);
            IExecutionDMContext[] initial = ask(session, result -> tracker.getService(IRunControl.class).getExecutionContexts(container, result));
            check(initial.length == 1, "initial thread list cached before worker creation");
            var uiBundle = Platform.getBundle("io.github.niwantha33.zew.ui");
            var diagnostic = uiBundle.loadClass("io.github.niwantha33.zew.ui.DebugBreakpointStatus")
                    .getDeclaredMethod("describe", org.eclipse.core.resources.IProject.class);
            diagnostic.setAccessible(true);
            DebugPlugin.getDefault().getBreakpointManager().setEnabled(false);
            String skipped = (String) diagnostic.invoke(null, org.eclipse.core.resources.ResourcesPlugin.getWorkspace()
                    .getRoot().getProject("HelloZephyrEditorSmoke"));
            check(skipped.contains("Skip All Breakpoints is ON"), "global breakpoint skip is diagnosed without silently overriding it");
            check(!DebugPlugin.getDefault().getBreakpointManager().isEnabled(), "diagnosis preserves the user's global skip state");
            DebugPlugin.getDefault().getBreakpointManager().setEnabled(true);
            var source = org.eclipse.core.resources.ResourcesPlugin.getWorkspace().getRoot()
                    .getProject("HelloZephyrEditorSmoke").getFile("src/remote_threads.c");
            check(source.exists(), "breakpoint belongs to the actual workspace C source");
            var lines = java.nio.file.Files.readAllLines(source.getLocation().toFile().toPath());
            int sourceLine = 0, nextLine = 0;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains("ZEW_STEP_START")) sourceLine = i + 1;
                if (lines.get(i).contains("ZEW_STEP_NEXT")) nextLine = i + 1;
            }
            check(sourceLine > 0 && nextLine == sourceLine + 1,
                    "source fixture exposes consecutive executable stepping lines");
            workspaceBreakpoint = org.eclipse.cdt.debug.core.CDIDebugModel.createLineBreakpoint(
                    source.getLocation().toOSString(), source,
                    org.eclipse.cdt.debug.core.model.ICBreakpointType.REGULAR, sourceLine,
                    true, 0, "", true);
            long installDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!workspaceBreakpoint.isInstalled() && System.nanoTime() < installDeadline) Thread.sleep(25);
            check(workspaceBreakpoint.isInstalled(), "native Eclipse C line breakpoint installs through the DSF breakpoint manager");
            var sourceDirector = (org.eclipse.cdt.dsf.gdb.launching.GdbSourceLookupDirector) launch.getSourceLocator();
            check(sourceDirector.getSubstitutionsPaths().containsKey(System.getProperty("zew.remote.compilationRoot")),
                    "compiler source alias is mapped to the workspace source root");
            check(sourceDirector.getCompilationPath(source.getLocation().toOSString()) != null,
                    "CDT breakpoint source lookup recognises the backend-enabled mapping container");
            RemoteDebugSmoke.<Object>ask(session, result -> tracker.getService(IRunControl.class).resume(container,
                    new RequestMonitor(session.getExecutor(), result) { @Override protected void handleSuccess() { result.done(); } }));
            awaitState(session, tracker, container, false);
            awaitState(session, tracker, container, true);
            IExecutionDMContext[] threads = ask(session, result -> tracker.getService(IRunControl.class).getExecutionContexts(container, result));
            check(threads.length == 3, "threads created without MI creation notifications appear after suspend");
            check(java.nio.file.Files.readString(Path.of(System.getenv("ZEW_THREAD_EVENT_LOG"))).lines()
                    .filter(line -> line.startsWith("=thread-created,")).count() >= 3,
                    "test relay actually withheld initial and worker creation notifications");
            IExecutionDMContext steppingThread = null;
            int workerFrames = 0;
            for (var thread : threads) {
                // Process stop alone is insufficient: the DSF thread model may
                // still be processing MI stopped events for newly discovered threads.
                awaitState(session, tracker, thread, true);
                IProcesses.IThreadDMData data = ask(session, result -> tracker.getService(IProcesses.class).getExecutionData(
                        DMContexts.getAncestorOfType(thread, IProcesses.IThreadDMContext.class), result));
                check(!"0".equals(data.getId()) && data.getId() != null && !data.getId().isBlank(), "real thread identity: " + data.getId());
                IStack.IFrameDMContext[] frames = ask(session, result -> tracker.getService(IStack.class).getFrames(thread, 0, 2, result));
                check(frames.length > 0, "stack frames available for " + data.getId());
                IStack.IFrameDMData frame = ask(session, result -> tracker.getService(IStack.class).getFrameData(frames[0], result));
                check(frame.getFunction() != null && !frame.getFunction().isBlank(), "nonblank frame label: " + frame.getFunction());
                if ("zew_second_stop".equals(frame.getFunction()) && frame.getLine() == sourceLine)
                    steppingThread = thread;
                else {
                    check("worker".equals(frame.getFunction()), "worker is halted in known fixture code: " + frame.getFunction());
                    workerFrames++;
                }
            }
            check(workerFrames == 2, "both discovered workers resolve to their own symbol-bearing frames");
            check(steppingThread != null, "current source frame resolves to the exact worker-ready breakpoint line");
            final IExecutionDMContext stepTarget = steppingThread;
            final int expectedLine = nextLine;
            boolean canStep = RemoteDebugSmoke.<Boolean>ask(session, result ->
                    tracker.getService(IRunControl.class).canStep(stepTarget, StepType.STEP_OVER, result));
            check(canStep, "native halted thread supports source Step Over");
            RemoteDebugSmoke.<Object>ask(session, result ->
                    tracker.getService(IRunControl.class).step(stepTarget, StepType.STEP_OVER,
                            new RequestMonitor(session.getExecutor(), result) {
                                @Override protected void handleSuccess() { result.done(); }
                            }));
            // Command acknowledgement, all-stop events and DSF stack-cache
            // availability are asynchronous. Neither an old suspended flag
            // nor a particular event reason proves that the step completed.
            // Require the exact NEW source line in an actual suspended frame.
            boolean stepped = false;
            String lastFrame = "no suspended frame";
            long stepDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < stepDeadline) {
                try {
                    IStack.IFrameDMContext[] top = ask(session, result -> {
                        var run = tracker.getService(IRunControl.class);
                        if (!run.isSuspended(stepTarget) || run.isStepping(stepTarget)) {
                            result.setData(new IStack.IFrameDMContext[0]);
                            result.done();
                        } else {
                            tracker.getService(IStack.class).getFrames(stepTarget, 0, 0, result);
                        }
                    });
                    if (top.length > 0) {
                        IStack.IFrameDMData after = ask(session, result ->
                                tracker.getService(IStack.class).getFrameData(top[0], result));
                        lastFrame = after.getFunction() + ":" + after.getLine();
                        if ("zew_second_stop".equals(after.getFunction())
                                && after.getLine() == expectedLine
                                && suspended(session, tracker, stepTarget)) {
                            stepped = true;
                            break;
                        }
                    }
                } catch (java.util.concurrent.ExecutionException failure) {
                    // The prior CI run observed this precise stack-service race.
                    // Do not suppress other DSF failures or report success here.
                    if (!(failure.getCause() instanceof CoreException core)
                            || !core.getStatus().getMessage().startsWith("Context is running:"))
                        throw failure;
                    lastFrame = core.getStatus().getMessage();
                }
                Thread.sleep(50);
            }
            check(stepped, "Step Over reaches the next executable line in the same function; last observed: " + lastFrame);
            awaitState(session, tracker, container, true);
            RemoteDebugSmoke.<Object>ask(session, result -> tracker.getService(IRunControl.class).resume(container,
                    new RequestMonitor(session.getExecutor(), result) { @Override protected void handleSuccess() { result.done(); } }));
            awaitState(session, tracker, container, false);
            RemoteDebugSmoke.<Object>ask(session, result -> tracker.getService(IRunControl.class).suspend(container,
                    new RequestMonitor(session.getExecutor(), result) { @Override protected void handleSuccess() { result.done(); } }));
            awaitState(session, tracker, container, true);
            IExecutionDMContext[] paused = ask(session, result -> tracker.getService(IRunControl.class).getExecutionContexts(container, result));
            check(paused.length == 3, "thread model survives a second resume and pause");
            boolean terminateRunning = Boolean.getBoolean("zew.remote.terminateRunning");
            if (terminateRunning) {
                RemoteDebugSmoke.<Object>ask(session, result -> tracker.getService(IRunControl.class).resume(container,
                        new RequestMonitor(session.getExecutor(), result) {
                            @Override protected void handleSuccess() { result.done(); }
                        }));
                awaitState(session, tracker, container, false);
            }
            var process = DMContexts.getAncestorOfType(container, IProcesses.IProcessDMContext.class);
            check(process != null, "selected inferior resolves to its debug process");
            // The toolbar uses IMultiTerminate for an inferior selection. Exercise
            // that path, rather than merely terminating the top-level launch.
            RemoteDebugSmoke.<Object>ask(session, result -> tracker.getService(IMultiTerminate.class).terminate(
                    new IProcesses.IThreadDMContext[] { process },
                    new RequestMonitor(session.getExecutor(), result) {
                        @Override protected void handleSuccess() { result.done(); }
                    }));
            long stopDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (DsfSession.isSessionActive(session.getId()) && System.nanoTime() < stopDeadline) Thread.sleep(50);
            check(!DsfSession.isSessionActive(session.getId()),
                    "inferior Terminate ends DSF session while " + (terminateRunning ? "running" : "suspended"));
            while (!launch.isTerminated() && System.nanoTime() < stopDeadline) Thread.sleep(50);
            check(launch.isTerminated(), "inferior Terminate ends the launch and local GDB process");
        } finally {
            if (workspaceBreakpoint != null) workspaceBreakpoint.delete();
            DebugPlugin.getDefault().getBreakpointManager().setEnabled(breakpointsWereEnabled);
            if (services != null) services.dispose();
            if (launch != null && launch.canTerminate()) launch.terminate();
            deleteTestConfiguration(configuration);
            // Debug launch/configuration lifecycle modifies the workspace
            // after EditorSmoke's earlier save. Persist it before the next
            // installed-Eclipse smoke process reopens this same test workspace.
            org.eclipse.core.resources.ResourcesPlugin.getWorkspace()
                    .save(true, new NullProgressMonitor());
        }
    }
}
