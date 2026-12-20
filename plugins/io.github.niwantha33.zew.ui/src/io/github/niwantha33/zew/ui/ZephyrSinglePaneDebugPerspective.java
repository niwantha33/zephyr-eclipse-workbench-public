// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import org.eclipse.ui.IFolderLayout;
import org.eclipse.ui.IPageLayout;
import org.eclipse.ui.IPerspectiveFactory;

/**
 * Switchable single-pane alternative to the Zephyr Hardware Debug
 * perspective: the same native CDT views, arranged like the VS Code Run
 * and Debug sidebar. The original {@link ZephyrHardwareDebugPerspective}
 * is unchanged — anyone who prefers the old layout keeps using it, and
 * both perspectives are listed under Window &gt; Perspective &gt; Open
 * Perspective, so switching between them is one click either way.
 *
 * <p>Layout follows the VS Code Run and Debug sidebar: the debug essentials
 * sit together in one left column — threads/call stack, variables, watch
 * expressions and breakpoints — stacked so they are visible at once instead
 * of being tabbed apart across the workbench. The register and memory
 * inspection views stay on the right, and the trace/console output stays
 * at the bottom. All views are the stock native CDT views; nothing here is
 * a custom-styled replacement.</p>
 */
public final class ZephyrSinglePaneDebugPerspective implements IPerspectiveFactory {
    public static final String ID = Activator.ID + ".singlePaneDebugPerspective";

    @Override public void createInitialLayout(IPageLayout layout) {
        String editor = layout.getEditorArea();
        layout.setEditorAreaVisible(true);

        // Single-pane debug sidebar, top to bottom: Debug (threads and
        // call stack) 30%, Variables 35%, Watch expressions 20%,
        // Breakpoints 15%. Nested folders split the same left column, so
        // all four essentials are visible together.
        IFolderLayout sidebar = layout.createFolder(
                "zew.debug.sidebar", IPageLayout.LEFT, 0.28f, editor);
        sidebar.addView("org.eclipse.debug.ui.DebugView");

        IFolderLayout variables = layout.createFolder(
                "zew.debug.variables", IPageLayout.BOTTOM, 0.70f, "zew.debug.sidebar");
        variables.addView("org.eclipse.debug.ui.VariableView");

        IFolderLayout watch = layout.createFolder(
                "zew.debug.watch", IPageLayout.BOTTOM, 0.50f, "zew.debug.variables");
        watch.addView("org.eclipse.debug.ui.ExpressionView");

        IFolderLayout breakpoints = layout.createFolder(
                "zew.debug.breakpoints", IPageLayout.BOTTOM, 0.43f, "zew.debug.watch");
        breakpoints.addView("org.eclipse.debug.ui.BreakpointView");

        IFolderLayout inspection = layout.createFolder(
                "zew.debug.inspection", IPageLayout.RIGHT, 0.70f, editor);
        inspection.addView(SocRegistersHandler.VIEW_ID);
        inspection.addView("org.eclipse.debug.ui.RegisterView");
        inspection.addView(ZephyrTargetMemoryHandler.MEMORY_VIEW_ID);

        IFolderLayout output = layout.createFolder(
                "zew.debug.output", IPageLayout.BOTTOM, 0.68f, editor);
        // Real views, not placeholders: the earlier perspective hid all
        // observability tabs until the user knew their exact Show View IDs.
        // These views stay passive until an explicit capture/load action.
        output.addView(ZephyrTraceConsoleView.ID);
        output.addView("org.eclipse.ui.console.ConsoleView");
        output.addView(ZephyrThreadView.ID);
        output.addView(ThreadTimelineView.ID);
        output.addView(ZephyrCpuLoadView.ID);
        output.addView(TraceCompassIntegrationView.ID);

        layout.addShowViewShortcut(SocRegistersHandler.VIEW_ID);
        layout.addShowViewShortcut("org.eclipse.debug.ui.RegisterView");
        layout.addShowViewShortcut("org.eclipse.debug.ui.VariableView");
        layout.addShowViewShortcut("org.eclipse.debug.ui.ExpressionView");
        layout.addShowViewShortcut("org.eclipse.debug.ui.BreakpointView");
        layout.addShowViewShortcut(ZephyrTargetMemoryHandler.MEMORY_VIEW_ID);
        layout.addShowViewShortcut(ZephyrTraceConsoleView.ID);
        layout.addShowViewShortcut(ZephyrThreadView.ID);
        layout.addShowViewShortcut(Activator.ID + ".threadTimeline");
        layout.addShowViewShortcut(Activator.ID + ".cpuLoad");
        layout.addShowViewShortcut(TraceCompassIntegrationView.ID);
        layout.addPerspectiveShortcut(ZephyrHardwareDebugPerspective.ID);
        layout.addPerspectiveShortcut("org.eclipse.debug.ui.DebugPerspective");
    }
}
