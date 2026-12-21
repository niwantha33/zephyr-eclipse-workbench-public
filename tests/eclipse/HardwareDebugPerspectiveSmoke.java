// SPDX-License-Identifier: Apache-2.0
package zew.smoke;

import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;

/** Verify the installed perspective factories and native view creation. */
public final class HardwareDebugPerspectiveSmoke {
    private HardwareDebugPerspectiveSmoke() { }

    public static void run() {
        var window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
        if (window == null || window.getActivePage() == null)
            throw new IllegalStateException("No active Eclipse workbench page.");
        var page = window.getActivePage();
        var previous = page.getPerspective();
        var registry = window.getWorkbench().getPerspectiveRegistry();
        try {
            for (boolean single : new boolean[] {false, true}) {
                String id = "io.github.niwantha33.zew.ui."
                        + (single ? "singlePaneDebugPerspective" : "hardwareDebugPerspective");
                var perspective = registry.findPerspectiveWithId(id);
                if (perspective == null) throw new IllegalStateException("Missing perspective " + id);
                verifyFactory(single ? "ZephyrSinglePaneDebugPerspective" : "ZephyrHardwareDebugPerspective", single);
                page.setPerspective(perspective);
                for (String view : new String[] {"org.eclipse.debug.ui.DebugView",
                        "org.eclipse.debug.ui.VariableView", "org.eclipse.debug.ui.ExpressionView",
                        "io.github.niwantha33.zew.ui.socRegisters",
                        "io.github.niwantha33.zew.ui.zephyrThreads"})
                    requireView(page, view);
                if (single) requireView(page, "org.eclipse.debug.ui.BreakpointView");
            }
            System.out.println("PASS HARDWARE DEBUG LAYOUT: installed factories and native views");
        } finally {
            if (previous != null) page.setPerspective(previous);
        }
    }

    // Eclipse may defer creating inactive stacked tabs. Record the installed
    // factory's layout separately from the native view creation smoke.
    private static void verifyFactory(String name, boolean breakpoints) {
        try {
            var bundle = org.eclipse.core.runtime.Platform.getBundle("io.github.niwantha33.zew.ui");
            var factory = (org.eclipse.ui.IPerspectiveFactory) bundle.loadClass(
                    "io.github.niwantha33.zew.ui." + name).getConstructor().newInstance();
            var views = new java.util.HashSet<String>();
            var folder = (org.eclipse.ui.IFolderLayout) java.lang.reflect.Proxy.newProxyInstance(
                    org.eclipse.ui.IFolderLayout.class.getClassLoader(),
                    new Class<?>[] {org.eclipse.ui.IFolderLayout.class}, (proxy, method, args) -> {
                        if (method.getName().equals("addView")) views.add((String) args[0]);
                        return null;
                    });
            var layout = (org.eclipse.ui.IPageLayout) java.lang.reflect.Proxy.newProxyInstance(
                    org.eclipse.ui.IPageLayout.class.getClassLoader(),
                    new Class<?>[] {org.eclipse.ui.IPageLayout.class}, (proxy, method, args) -> {
                        if (method.getName().equals("getEditorArea")) return "editor";
                        if (method.getName().equals("createFolder")) return folder;
                        if (method.getName().equals("addView")) views.add((String) args[0]);
                        return null;
                    });
            factory.createInitialLayout(layout);
            for (String id : new String[] {"org.eclipse.debug.ui.DebugView",
                    "org.eclipse.debug.ui.VariableView", "org.eclipse.debug.ui.ExpressionView",
                    "io.github.niwantha33.zew.ui.socRegisters",
                    "io.github.niwantha33.zew.ui.zephyrThreads"})
                if (!views.contains(id)) throw new IllegalStateException(name + " missing " + id);
            if (views.contains("org.eclipse.debug.ui.BreakpointView") != breakpoints)
                throw new IllegalStateException(name + " incorrect breakpoint layout.");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot inspect installed perspective factory.", error);
        }
    }

    private static void requireView(IWorkbenchPage page, String id) {
        if (PlatformUI.getWorkbench().getViewRegistry().find(id) == null)
            throw new IllegalStateException("No registered view " + id);
        try {
            if (page.showView(id, null, IWorkbenchPage.VIEW_CREATE) == null)
                throw new IllegalStateException("Cannot create view " + id);
        } catch (org.eclipse.ui.PartInitException error) {
            throw new IllegalStateException("Cannot create view " + id, error);
        }
    }
}
