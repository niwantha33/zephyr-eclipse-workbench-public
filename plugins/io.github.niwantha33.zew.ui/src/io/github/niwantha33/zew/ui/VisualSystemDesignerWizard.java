// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualSystemModel;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.wizard.Wizard;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.ui.INewWizard;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.dialogs.WizardNewFileCreationPage;
import org.eclipse.ui.ide.IDE;

/** Creates an empty, versioned architecture without changing application source. */
public final class VisualSystemDesignerWizard extends Wizard implements INewWizard {
    private IWorkbench workbench;
    private IStructuredSelection selection;
    private WizardNewFileCreationPage page;

    @Override public void init(IWorkbench workbench, IStructuredSelection selection) {
        this.workbench = workbench;
        this.selection = selection;
        setWindowTitle("New Zephyr System Design");
    }
    @Override public void addPages() {
        page = new WizardNewFileCreationPage("systemDesign", selection) {
            @Override protected InputStream getInitialContents() {
                return new ByteArrayInputStream(new VisualSystemModel().serialize().getBytes(StandardCharsets.UTF_8));
            }
        };
        page.setTitle("Zephyr System Design");
        page.setDescription("Create a project-local graphical system architecture.");
        page.setFileExtension("zewsystem");
        page.setFileName("system.zewsystem");
        addPage(page);
    }
    @Override public boolean performFinish() {
        var file = page.createNewFile();
        if (file == null) return false;
        var window = workbench.getActiveWorkbenchWindow();
        if (window != null && window.getActivePage() != null) {
            try { IDE.openEditor(window.getActivePage(), file, VisualSystemDesignerEditor.ID); }
            catch (PartInitException ex) {
                MessageDialog.openError(getShell(), "Open system design", ex.getMessage());
            }
        }
        return true;
    }
}
