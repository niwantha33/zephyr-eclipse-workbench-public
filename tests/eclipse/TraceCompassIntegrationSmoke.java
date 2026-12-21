// SPDX-License-Identifier: Apache-2.0
package zew.smoke;

import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.PlatformUI;

/**
 * Optional Trace Compass integration must open in a clean Eclipse installation
 * with no Trace Compass plug-ins, capture, trace viewer, Python or probe.
 */
public final class TraceCompassIntegrationSmoke {
    private TraceCompassIntegrationSmoke() {}

    public static void run() throws Exception {
        var window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
        var page = window.getActivePage();
        var view = page.showView("io.github.niwantha33.zew.ui.traceCompassIntegration");
        try {
            var type = view.getClass();
            var browserField = type.getDeclaredField("browser");
            browserField.setAccessible(true);
            var browser = (org.eclipse.swt.browser.Browser) browserField.get(view);
            // In Eclipse the perspective alone is insufficient: a usable
            // CTF reader bundle must also be installed and resolvable.
            var bridge = org.eclipse.core.runtime.Platform.getBundle(
                    "io.github.niwantha33.zew.ui").loadClass(
                    "io.github.niwantha33.zew.ui.TraceCompassNativeBridge");
            var isInstalled = bridge.getDeclaredMethod("installed");
            isInstalled.setAccessible(true);
            boolean installed = Boolean.TRUE.equals(isInstalled.invoke(null));
            var availability = bridge.getDeclaredMethod("availability");
            availability.setAccessible(true);
            Object problem = availability.invoke(null);
            if (installed != (problem == null))
                throw new AssertionError("Trace Compass installed state and capability diagnosis disagree");
            var traceOpen = bridge.getDeclaredMethod("open",
                    java.nio.file.Path.class, org.eclipse.swt.widgets.Shell.class);
            if (!java.lang.reflect.Modifier.isStatic(traceOpen.getModifiers()))
                throw new AssertionError("Direct installed Trace Compass CTF opener missing");
            // The CTF reader expects the directory, not its metadata file.
            // A previous implementation sent metadata and never opened the trace.
            var traceArgument = bridge.getDeclaredMethod("traceDirectoryArgument",
                    java.nio.file.Path.class);
            traceArgument.setAccessible(true);
            var exampleCtf = java.nio.file.Path.of("trace-123", "ctf");
            var resolved = (String) traceArgument.invoke(null, exampleCtf);
            if (!resolved.equals(exampleCtf.toAbsolutePath().normalize().toString())
                    || resolved.endsWith("metadata"))
                throw new AssertionError("Native Trace Compass must receive the CTF directory");
            // Passive smoke never calls open: that would link into the workspace.

            if (browser != null) {
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
                var display = browser.getDisplay();
                boolean loaded = false;
                while (!loaded && System.nanoTime() < deadline) {
                    try {
                        loaded = Boolean.TRUE.equals(browser.evaluate(
                                "return typeof window.zewTraceState === 'function' "
                                + "&& !!document.querySelector('[data-action=native]') "
                                + "&& !!document.querySelector('[data-action=install]') "
                                + "&& !!document.querySelector('[data-action=inspect]')"));
                    } catch (RuntimeException pending) { /* document not ready */ }
                    if (!loaded && !display.readAndDispatch()) Thread.sleep(10);
                }
                if (!loaded) throw new AssertionError("Trace Compass guide did not render");
                // BrowserFunction's ready callback is queued on the UI thread.
                // The enclosing smoke runs inside syncExec, so inspect the
                // presentation model here without waiting for that callback.
                var state = type.getDeclaredField("traceCompassInstalled");
                state.setAccessible(true);
                if (state.getBoolean(view) != installed)
                    throw new AssertionError("Trace Compass presentation state differs from installation");
            } else {
                var perspectiveField = type.getDeclaredField("nativePerspective");
                perspectiveField.setAccessible(true);
                var button = (Button) perspectiveField.get(view);
                var installField = type.getDeclaredField("installInEclipse");
                installField.setAccessible(true);
                var installButton = (Button) installField.get(view);
                if (button == null || button.isEnabled() != installed || installButton == null
                        || !installButton.getText().contains("Install Trace Compass")
                        || installButton.isEnabled() == installed)
                    throw new AssertionError("Native fallback action states do not match installation");
            }
            // Regression: the reported C:\\eclipse\\trace-compass path was a
            // directory, not an executable. Never send it to the Python bridge
            // and misreport the validated CTF as a viewer failure.
            var validateStandalone = type.getDeclaredMethod(
                    "standaloneExecutableIssue", String.class);
            validateStandalone.setAccessible(true);
            java.nio.file.Path folder = java.nio.file.Files.createTempDirectory("zew-tc-folder-");
            try {
                String issue = (String) validateStandalone.invoke(null, folder.toString());
                if (issue == null || !issue.contains("FOLDER")
                        || !issue.contains("Open CTF in installed Trace Compass"))
                    throw new AssertionError("Standalone folder must be rejected with native installed-viewer guidance");
                if (validateStandalone.invoke(null, "") != null)
                    throw new AssertionError("Empty standalone path should preserve PATH/env detection");
                if (validateStandalone.invoke(null, folder.resolve("missing.exe").toString()) == null)
                    throw new AssertionError("Missing standalone .exe should be rejected before starting helper");
            } finally {
                java.nio.file.Files.deleteIfExists(folder);
            }
            if (browser == null) {
                var nativeFallbackField = type.getDeclaredField("inspectWorkbench");
                nativeFallbackField.setAccessible(true);
                var fallback = (Button) nativeFallbackField.get(view);
                if (fallback.isEnabled() || !fallback.getText().contains("Workbench"))
                    throw new AssertionError("Native CTF viewer must remain disabled until a trace is selected");
            }
            var classify = type.getDeclaredMethod("classifyHandoff",
                    String.class, int.class, boolean.class);
            classify.setAccessible(true);
            String missingViewer = "{\"capture_full\": true, \"decode\": \"validated\", "
                    + "\"status\": \"viewer-unavailable\"}";
            if (!"viewer-unavailable".equals(classify.invoke(null, missingViewer, 2, false)))
                throw new AssertionError("The expected missing optional executable must be a handled state");
            if (!"launch-requested".equals(classify.invoke(
                    null, "{\"status\": \"launch-requested\"}", 0, false)))
                throw new AssertionError("Verified standalone launch request must remain supported");
            for (var rejected : new Object[][] {
                    {missingViewer, 0, false}, // cannot claim a valid launch
                    {missingViewer, 2, true},  // partial receipt cannot be trusted
                    {"{\"status\": \"launch-requested\"}", 2, false},
                    {"{\"status\": \"viewer-unavailable\", \"status\": \"launch-requested\"}", 2, false},
                    {"{\"status\": \"blocked\"}", 3, false},
            }) {
                boolean failedClosed = false;
                try {
                    classify.invoke(null, rejected);
                } catch (java.lang.reflect.InvocationTargetException exception) {
                    failedClosed = exception.getCause() instanceof java.io.IOException;
                }
                if (!failedClosed)
                    throw new AssertionError("Invalid Trace Compass bridge state must fail closed");
            }
            // Do NOT click: smoke must not open a wizard or download software.
            var installation = type.getDeclaredField("installationMessage");
            installation.setAccessible(true);
            if (!((String) installation.get(view)).contains(installed ? "INSTALLED" : "NOT INSTALLED"))
                throw new AssertionError("Trace Compass state must be explained without probing");
            var statusField = type.getDeclaredField("operationMessage");
            statusField.setAccessible(true);
            if (!"No Trace Compass operation started.".equals(statusField.get(view)))
                throw new AssertionError("Opening integration must remain passive");
            var jobField = type.getDeclaredField("handoff");
            jobField.setAccessible(true);
            if (jobField.get(view) != null)
                throw new AssertionError("No standalone viewer may start on page creation");
            var capture = type.getDeclaredField("savedCapture");
            capture.setAccessible(true);
            if (capture.get(view) != null)
                throw new AssertionError("No arbitrary project trace may be preselected");
            System.out.println("TraceCompassIntegrationSmoke PASS: optional plug-in detection and passive launch");
        } finally {
            page.hideView(view);
        }
    }
}
