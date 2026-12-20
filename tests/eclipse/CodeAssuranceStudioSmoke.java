// SPDX-License-Identifier: Apache-2.0
package zew.smoke;

import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Table;
import org.eclipse.ui.PlatformUI;

/** Installed workbench: safe empty-state, native controls and command discovery. */
public final class CodeAssuranceStudioSmoke {
    private CodeAssuranceStudioSmoke() {}
    private static Object field(Object object, String name) throws Exception {
        var f = object.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(object);
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError("Code Assurance Studio: " + message);
    }
    public static void run() throws Exception {
        var page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
        var view = page.showView("io.github.niwantha33.zew.ui.codeAssuranceStudio");
        try {
            check(((Label) field(view, "summary")).getText().contains("No evidence"), "safe empty state");
            check(!((Button) field(view, "importReview")).getEnabled(), "review import requires evidence");
            for (String action : new String[] {"openSource", "localReview", "openFile", "reviewFile", "scan"}) {
                check(!((Button) field(view, action)).getEnabled(), "source actions disabled: " + action);
            }
            for (String name : new String[] {"findings", "sources", "coverage", "origins", "rights"}) {
                check(((Table) field(view, name)).getItemCount() == 0, "no invented data: " + name);
            }
            check(((Label) field(view, "reviewStatus")).getText().contains("not established"),
                    "no false approval");
            System.out.println("CodeAssuranceStudioSmoke PASS: installed native empty-state and review guardrails");
        } finally {
            page.hideView(view);
        }
    }
}
