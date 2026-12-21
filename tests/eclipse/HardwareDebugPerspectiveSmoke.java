// SPDX-License-Identifier: Apache-2.0
package zew.smoke;

import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;

/**
 * Native installed-workbench verification that the debug layout is
 * switchable: the original Zephyr Hardware Debug perspective keeps its
 * old layout, and the new Zephyr Debug (Single Pane) perspective shows
 * the single-pane debug sidebar. No target operations are invoked.
 */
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
            // Old way, unchanged: Debug view on the left, Variables and
            // Watch in the right inspection stack, SVD Register Explorer
            // present — and no Breakpoints view, as before.
            var oldLayout = registry.findPerspectiveWithId(
                    "io.github.niwantha33.zew.ui.hardwareDebugPerspective");
            if (oldLayout == null)
                throw new IllegalStateException("Zephyr Hardware Debug perspective missing.");
            page.setPerspective(oldLayout);
            requireView(page, "org.eclipse.debug.ui.DebugView", "old Hardware Debug layout");
            requireView(page, "org.eclipse.debug.ui.VariableView", "old Hardware Debug layout");
            requireView(page, "org.eclipse.debug.ui.ExpressionView", "old Hardware Debug layout");
            requireView(page, "io.github.niwantha33.zew.ui.socRegisters", "old Hardware Debug layout");
            requireView(page, "io.github.niwantha33.zew.ui.zephyrThreads", "old Hardware Debug layout");
            if (page.findViewReference("org.eclipse.debug.ui.BreakpointView") != null)
                throw new IllegalStateException(
                        "Old Hardware Debug layout must not gain a Breakpoints view.");
            System.out.println("PASS HARDWARE DEBUG LAYOUT: old layout unchanged (Debug, Variables, Watch, SVD explorer, no Breakpoints)");

            // New way: single-pane sidebar — Debug, Variables, Watch and
            // Breakpoints all present at once, with the SVD Register
            // Explorer still on the right.
            var singlePane = registry.findPerspectiveWithId(
                    "io.github.niwantha33.zew.ui.singlePaneDebugPerspective");
            if (singlePane == null)
                throw new IllegalStateException("Zephyr Debug (Single Pane) perspective missing.");
            page.setPerspective(singlePane);
            requireView(page, "org.eclipse.debug.ui.DebugView", "single-pane sidebar");
            requireView(page, "org.eclipse.debug.ui.VariableView", "single-pane sidebar");
            requireView(page, "org.eclipse.debug.ui.ExpressionView", "single-pane sidebar");
            requireView(page, "org.eclipse.debug.ui.BreakpointView", "single-pane sidebar");
            requireView(page, "io.github.niwantha33.zew.ui.socRegisters", "single-pane sidebar");
            requireView(page, "io.github.niwantha33.zew.ui.zephyrThreads", "single-pane sidebar");
            System.out.println("PASS HARDWARE DEBUG LAYOUT: single-pane sidebar with Debug, Variables, Watch, Breakpoints");
        } finally {
            if (previous != null) page.setPerspective(previous);
        }
    }

    private static void requireView(IWorkbenchPage page, String viewId, String layout) {
        // Inactive tabs can have a view reference before SWT creates the view.
        if (page.findViewReference(viewId) == null)
            throw new IllegalStateException(layout + " is missing view " + viewId + ".");
    }
}
