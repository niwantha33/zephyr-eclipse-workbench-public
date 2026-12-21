// SPDX-License-Identifier: Apache-2.0
package zew.smoke;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.eclipse.core.runtime.Platform;
import org.eclipse.swt.SWT;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PlatformUI;

/** Installed Eclipse UI smoke; screenshots show TEST FIXTURES, never physical hardware. */
public final class HardwareStudioSmoke {
    private HardwareStudioSmoke() {}

    private static Object field(Object value, String name) throws Exception {
        var f = value.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(value);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("Hardware Studio: " + message);
    }

    private static boolean loaded(Browser browser) {
        try {
            return Boolean.TRUE.equals(browser.evaluate(
                    "return !!document.getElementById('navigation')"
                            + " && !!document.getElementById('detail')"
                            + " && !!document.getElementById('theme');"));
        } catch (RuntimeException pending) {
            return false;
        }
    }

    private static void settle(Browser browser) throws Exception {
        long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(7);
        Display display = browser.getDisplay();
        while (System.nanoTime() < until && !browser.isDisposed()) {
            if (loaded(browser)) return;
            if (!display.readAndDispatch()) Thread.sleep(15);
        }
        throw new AssertionError("Installed Hardware Studio browser did not render its offline DOM");
    }

    // WebKitGTK cannot synchronously call a BrowserFunction from evaluate().
    // Exercise the identical Java handler directly for authorization checks.
    private static Object action(org.eclipse.ui.IViewPart view, String name, String path) throws Exception {
        var handler = view.getClass().getDeclaredMethod("handleBrowserAction", Object[].class);
        handler.setAccessible(true);
        return handler.invoke(view, (Object) new Object[] {name, path});
    }

    private static Object eval(Browser browser, String expression) {
        return browser.evaluate("return " + expression + ";");
    }

    /** Wait for the new document, not merely the previous document's DOM. */
    private static void awaitDocument(Browser browser, String predicate, String message) throws Exception {
        long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(7);
        Display display = browser.getDisplay();
        while (System.nanoTime() < until && !browser.isDisposed()) {
            try {
                if (loaded(browser) && Boolean.TRUE.equals(eval(browser, predicate))) return;
            } catch (RuntimeException pending) { /* browser document is being replaced */ }
            if (!display.readAndDispatch()) Thread.sleep(15);
        }
        throw new AssertionError("Hardware Studio: " + message);
    }

    private static void verifyEvidenceTransition(org.eclipse.ui.IViewPart view, Browser web,
            Class<?> snapshotType, Object empty) throws Exception {
        check(web.execute("document.querySelector('[data-filter=disabled]').click();"),
                "disabled filter executes in the installed renderer");
        check(Boolean.TRUE.equals(eval(web,
                "document.querySelectorAll('#navigation .nav-item').length===1"
                + " && document.querySelector('#navigation .nav-item').dataset.path==='/soc/uart@5000'")),
                "disabled node remains visible only in the correct status filter");
        check(web.execute("document.querySelector('[data-filter=enabled]').click();"),
                "enabled filter executes in the installed renderer");
        check(Boolean.TRUE.equals(eval(web,
                "document.querySelectorAll('#navigation .nav-item').length===5"
                + " && !document.querySelector('#navigation [data-path=\"/soc/uart@5000\"]')")),
                "disabled and unknown peripherals are not presented as enabled");
        check(web.execute("document.querySelector('[data-filter=all]').click();"),
                "restore all observed nodes");
        check(Boolean.TRUE.equals(eval(web,
                "document.querySelectorAll('#navigation .nav-item').length===7"
                + " && document.querySelector('#navigation [data-path=\"/soc/unknown@6000\"]')"
                + ".getAttribute('aria-label').includes(' — unknown — ')")),
                "unknown status remains visible and explicitly labelled");

        check("QUEUED".equals(action(view, "focus", "/leds/led0")),
                "exact observed node is accepted for focus");
        awaitDocument(web,
                "document.getElementById('detail').textContent.includes('/leds/led0')"
                + " && document.getElementById('references').textContent.includes('gpios')"
                + " && document.getElementById('references').textContent.includes('/soc/gpio@4000')"
                + " && document.getElementById('openSource').disabled",
                "resolved reference and historical source restriction survive focus navigation");
        check("/leds/led0".equals(field(view, "focus")), "native focus follows verified node");
        for (String action : List.of("flash", "debug", "writeRegister", "openUrl")) {
            check("DENIED".equals(action(view, action, "/leds/led0")),
                    "bridge rejects unsupported host operation: " + action);
        }
        check("DENIED".equals(action(view, "focus", "/not-observed")),
                "bridge rejects unknown node");
        check("DENIED".equals(action(view, "refresh", "../other-project")),
                "bridge rejects arbitrary refresh argument");

        // Replace the synthetic observation with unavailable evidence, just
        // as a context change or failed build can invalidate a prior view.
        view.getClass().getMethod("displayObservation", snapshotType, String.class)
                .invoke(view, empty, "");
        awaitDocument(web,
                "document.getElementById('evidencePill').textContent==='NO BUILD'"
                + " && document.querySelectorAll('#navigation .nav-item').length===0"
                + " && document.querySelectorAll('#cards .node').length===0"
                + " && document.getElementById('openSource').disabled"
                + " && document.getElementById('openGraph').disabled",
                "unavailable evidence clears nodes and disables navigation");
        check(field(view, "snapshot") == empty, "native view discarded previous observation");
        for (String action : List.of("focus", "source", "graph", "topology")) {
            check("DENIED".equals(action(view, action, "/leds/led0")),
                    "previously observed node is rejected after evidence is cleared: " + action);
        }
        System.out.println("PASS installed Hardware Studio evidence transition: status, resolved links and revoked navigation");
    }

    private static void sourceOnlyOverlay(org.eclipse.ui.IWorkbenchPage page,
            org.eclipse.ui.IViewPart view, Browser browser) throws Exception {
        var workspace = org.eclipse.core.resources.ResourcesPlugin.getWorkspace();
        var project = workspace.getRoot().getProject("ZewDtsSourceOnlySmoke");
        check(!project.exists(), "source-only fixture project name is unused");
        project.create(null);
        try {
            project.open(null);
            var overlay = project.getFile("app.overlay");
            overlay.create(new java.io.ByteArrayInputStream(new byte[0]), true, null);
            var select = view.getClass().getDeclaredMethod("displayCurrentProject", org.eclipse.core.resources.IProject.class);
            select.setAccessible(true);
            select.invoke(view, project);
            Display display = view.getSite().getShell().getDisplay();
            if (browser != null) {
                long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
                boolean shown = false;
                while (System.nanoTime() < until && !browser.isDisposed()) {
                    if (loaded(browser) && Boolean.TRUE.equals(eval(browser,
                            "document.getElementById('projectTitle').textContent === 'ZewDtsSourceOnlySmoke'"
                            + " && !document.getElementById('editOverlay').disabled"
                            + " && document.getElementById('evidencePill').textContent === 'NO BUILD'"))) {
                        shown = true;
                        break;
                    }
                    if (!display.readAndDispatch()) Thread.sleep(15);
                }
                check(shown, "source-only project can edit overlay before the first build");
                check("DENIED".equals(action(view, "overlay", "../file")),
                        "overlay bridge denies arbitrary paths");
                check("QUEUED".equals(action(view, "overlay", "")),
                        "fixed overlay action accepted for source-only project");
            } else {
                var overlayButton = (org.eclipse.swt.widgets.Button) field(view, "fallbackOverlay");
                check(overlayButton.getEnabled(), "native fallback enables editing before the first build");
                overlayButton.notifyListeners(SWT.Selection, new org.eclipse.swt.widgets.Event());
            }
            long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
            while (System.nanoTime() < until) {
                var editor = page.getActiveEditor();
                if (editor != null && editor.getEditorInput() instanceof org.eclipse.ui.IFileEditorInput input
                        && input.getFile().equals(overlay)) {
                    page.closeEditor(editor, false);
                    return;
                }
                if (!display.readAndDispatch()) Thread.sleep(15);
            }
            throw new AssertionError("Source-only overlay action did not open the existing project file");
        } finally {
            project.delete(true, true, null);
        }
    }

    private static void capture(Shell shell, Path destination) throws Exception {
        shell.layout(true, true);
        shell.redraw();
        shell.update();
        for (int i = 0; i < 100 && shell.getDisplay().readAndDispatch(); i++) {
            shell.update();
        }
        var bounds = shell.getBounds().intersection(
                shell.getDisplay().getPrimaryMonitor().getBounds());
        check(bounds.width >= 900 && bounds.height >= 550, "screenshot was clipped");
        Files.createDirectories(destination.getParent());
        Image shot = new Image(shell.getDisplay(), bounds.width, bounds.height);
        try {
            GC gc = new GC(shell.getDisplay());
            try { gc.copyArea(shot, bounds.x, bounds.y); }
            finally { gc.dispose(); }
            ImageLoader writer = new ImageLoader();
            writer.data = new ImageData[] {shot.getImageData()};
            writer.save(destination.toString(), SWT.IMAGE_PNG);
        } finally { shot.dispose(); }
        check(Files.size(destination) > 4096, "screenshot is unexpectedly empty");
    }

    private static void screenshotMatrix(Browser browser) throws Exception {
        String target = System.getenv("ZEW_SCREENSHOT_DIR");
        if (target == null || target.isBlank()) return;
        Shell shell = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell();
        var screen = shell.getDisplay().getPrimaryMonitor().getBounds();
        if (screen.width < 1920 || screen.height < 1080) {
            System.out.println("HardwareStudioScreenshot NOT QUALIFIED: display below 1920x1080");
            return;
        }
        var previous = shell.getBounds();
        boolean wasMaximized = shell.getMaximized();
        try {
            shell.setMaximized(false);
            for (int[] resolution : new int[][] {{1366, 768}, {1920, 1080}}) {
                shell.setBounds(screen.x, screen.y, resolution[0], resolution[1]);
                shell.setActive();
                shell.layout(true, true);
                for (String theme : new String[] {"dark", "light"}) {
                    String js = "document.documentElement.classList.toggle('light', '"
                            + theme + "' === 'light');";
                    check(browser.execute(js), "failed to render selected screenshot theme");
                    String name = "hardware-studio-fixture-" + resolution[0] + "x"
                            + resolution[1] + "-" + theme + ".png";
                    capture(shell, Path.of(target).resolve(name));
                }
            }
        } finally {
            shell.setBounds(previous);
            shell.setMaximized(wasMaximized);
            shell.layout(true, true);
        }
    }

    private static Object fixtureSnapshot(org.osgi.framework.Bundle bundle) throws Exception {
        Class<?> node = bundle.loadClass("io.github.niwantha33.zew.ui.DtsGraphModel$Node");
        Class<?> edge = bundle.loadClass("io.github.niwantha33.zew.ui.DtsGraphModel$Edge");
        Class<?> snapshot = bundle.loadClass("io.github.niwantha33.zew.ui.DtsGraphModel$Snapshot");
        var nodeCtor = node.getConstructor(String.class, String.class, String.class,
                String.class, String.class, int.class);
        var edgeCtor = edge.getConstructor(String.class, String.class,
                String.class, String.class, String.class);
        var nodes = List.of(
                nodeCtor.newInstance("/", "/", "okay", "", "", 1),
                nodeCtor.newInstance("/soc", "soc", "okay", "", "", 2),
                nodeCtor.newInstance("/soc/gpio@4000", "gpio@4000", "okay",
                        "fixture,gpio", "gpio0", 3),
                nodeCtor.newInstance("/soc/uart@5000", "uart@5000", "disabled",
                        "fixture,uart", "", 4),
                nodeCtor.newInstance("/leds", "leds", "okay", "gpio-leds", "", 5),
                nodeCtor.newInstance("/leds/led0", "led0", "okay", "", "led0", 6),
                nodeCtor.newInstance("/soc/unknown@6000", "unknown@6000", "unknown",
                        "fixture,unknown", "", 7));
        var edges = List.of(edgeCtor.newInstance("/leds/led0", "/soc/gpio@4000",
                "gpio", "gpios", "[0] pin=22"));
        return snapshot.getConstructor(String.class, String.class, String.class,
                Path.class, List.class, List.class)
                .newInstance("built", "CI FIXTURE ONLY — NO REAL BOARD OR PROBE",
                        "f".repeat(64), Path.of("/unavailable/ci-fixture/zephyr.dts"),
                        nodes, edges);
    }

    public static void run() throws Exception {
        var page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
        var bundle = Platform.getBundle("io.github.niwantha33.zew.ui");
        check(bundle != null && bundle.getEntry("hardware-studio/index.html") != null,
                "offline HTML exists in installed plugin");
        String html;
        try (var input = bundle.getEntry("hardware-studio/index.html").openStream()) {
            html = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        check(html.contains("__HARDWARE_STUDIO_DATA__")
                        && html.contains("Device explorer")
                        && !html.contains("https://"),
                "offline UI and only locally bundled content");
        var view = page.showView("io.github.niwantha33.zew.ui.hardwareStudio");
        check("Configuration Studio — DTS Topology".equals(view.getTitle()),
                "topology belongs to Configuration Studio without changing the restored view ID");
        check("HardwareStudioView".equals(view.getClass().getSimpleName()),
                "new Eclipse ViewPart registered");
        var browser = field(view, "browser");
        var fallback = field(view, "fallback");
        check((browser instanceof Browser web && !web.isDisposed())
                        || (fallback instanceof Label label && !label.isDisposed()
                                && label.getText().contains("browser is unavailable")),
                "native browser or accessible browser-missing fallback");
        var model = bundle.loadClass("io.github.niwantha33.zew.ui.DtsGraphModel");
        var snapshotType = bundle.loadClass("io.github.niwantha33.zew.ui.DtsGraphModel$Snapshot");
        var empty = model.getMethod("unavailable", String.class)
                .invoke(null, "CI fixture — no built hardware");
        view.getClass().getMethod("displayObservation", snapshotType, String.class)
                .invoke(view, empty, "");
        check(field(view, "snapshot") == empty, "unknown evidence is never invented");

        if (browser instanceof Browser web) {
            settle(web);
            var fixture = fixtureSnapshot(bundle);
            view.getClass().getMethod("displayObservation", snapshotType, String.class)
                    .invoke(view, fixture, "/soc");
            settle(web);
            check(String.valueOf(eval(web, "document.getElementById('graphCount').textContent"))
                            .contains("observed"),
                    "real installed renderer displays the explicit test-only node count");
            check(String.valueOf(eval(web, "document.getElementById('evidencePill').textContent"))
                            .contains("CI FIXTURE"),
                    "screenshot fixture must be visibly labelled as NOT REAL HARDWARE");
            check(Boolean.TRUE.equals(eval(web, "document.getElementById('openSource').disabled")),
                    "no source action is offered for an unverified CI fixture");
            check(Boolean.TRUE.equals(eval(web, "document.getElementById('openGraph').disabled")) == false,
                    "classic graph fallback is accessible for a selected test node");
            check(web.execute("document.getElementById('search').value='uart';"
                            + "document.getElementById('search').dispatchEvent(new Event('input'));"),
                    "search is executable");
            check(String.valueOf(eval(web, "document.getElementById('navCount').textContent"))
                            .startsWith("1 matching"),
                    "search filters exact observed nodes");
            check(web.execute("document.getElementById('search').value='';"
                            + "document.getElementById('search').dispatchEvent(new Event('input'));"),
                    "restore navigator");
            screenshotMatrix(web);
            verifyEvidenceTransition(view, web, snapshotType, empty);
        } else {
            System.out.println("HardwareStudioBrowser NOT QUALIFIED: SWT Browser runtime missing");
        }
        sourceOnlyOverlay(page, view, browser instanceof Browser web ? web : null);
        page.hideView(view);
        if (browser instanceof Browser web)
            check(web.isDisposed(), "browser releases native resources on close");
        var physical = page.showView("io.github.niwantha33.zew.ui.physicalHardwareStudio");
        check("Hardware Studio — Package and Signals".equals(physical.getTitle()),
                "dedicated physical view registered separately from topology");
        check(bundle.getEntry("hardware-studio/package.html") != null,
                "physical view offline resource installed");
        physical.getClass().getMethod("displayObservation", snapshotType, String.class)
                .invoke(physical, empty, "");
        var physicalBrowser = field(physical, "browser");
        if (physicalBrowser instanceof Browser web) {
            long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(7);
            boolean ready = false;
            while (System.nanoTime() < until && !web.isDisposed()) {
                try {
                    ready = Boolean.TRUE.equals(eval(web, "!!document.getElementById('package')"
                            + " && document.getElementById('package').hidden"
                            + " && !!document.getElementById('details')"));
                } catch (RuntimeException pending) { /* browser loading */ }
                if (ready) break;
                if (!web.getDisplay().readAndDispatch()) Thread.sleep(15);
            }
            check(ready, "unsupported or missing board does not fabricate package pins");
            check("DENIED".equals(action(view, "configuration", "/soc/uart@4000")),
                    "configuration return rejects an unobserved node and missing project/build");
            check("DENIED".equals(action(view, "configuration", "../other-project")),
                    "configuration return rejects an arbitrary path");
        }
        page.hideView(physical);
        System.out.println("HardwareStudioSmoke PASS");
    }
}
