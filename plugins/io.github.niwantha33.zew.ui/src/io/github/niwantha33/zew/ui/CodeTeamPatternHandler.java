// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeRuleEngine;
import io.github.niwantha33.zew.core.CodeTeamPatterns;
import java.util.List;
import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.swt.SWT;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IFileEditorInput;
import org.eclipse.ui.handlers.HandlerUtil;

/**
 * Team Pattern Brief command: show the plain-text brief built from the
 * project's {@code .zew-patterns} library, ready to copy to any AI
 * assistant before it writes code.
 *
 * <p>The brief is guidance the human carries. This command makes no
 * model or network call, writes nothing, and does not control external
 * AI tools. When the selected file is a C/C++ source file, the existing
 * rule scan also runs and findings are read back as broken team
 * patterns, by rule link only — no second analyser, no guessed
 * provenance. Humanize and the explain-back sign-off remain the
 * enforcement side.</p>
 */
public final class CodeTeamPatternHandler extends AbstractHandler {
    private static final String TITLE = "Team pattern brief";

    @Override public Object execute(ExecutionEvent event) throws ExecutionException {
        IFile file = selectedFile(event);
        IProject project = file != null ? file.getProject() : selectedProject(event);
        if (project == null || !CodeRuleCheck.isZephyrProject(project)) {
            throw new ExecutionException(
                    "Select a file in a Zephyr project to see its team pattern brief.");
        }
        CodeTeamPatterns library = CodeRuleCheck.patternsFor(project);
        List<CodeTeamPatterns.Mismatch> mismatches = List.of();
        if (file != null && CodeRuleMarkers.isSourceFile(file.getName())
                && !library.isEmpty()) {
            try {
                CodeRuleEngine.Report report = CodeRuleCheck.checkFile(file);
                mismatches = library.mismatches(report.findings());
            } catch (Exception unchecked) {
                // The brief still stands; a file that cannot be checked
                // simply shows no mismatch section.
                mismatches = List.of();
            }
        }
        new BriefDialog(HandlerUtil.getActiveShell(event), project.getName(),
                file, library, mismatches).open();
        return null;
    }

    /** Context-menu file wins; otherwise the open editor's file. */
    private static IFile selectedFile(ExecutionEvent event) {
        var selection = HandlerUtil.getCurrentSelection(event);
        if (selection instanceof IStructuredSelection items && items.size() == 1) {
            Object first = items.getFirstElement();
            if (first instanceof IFile file) return file;
            if (first instanceof IResource) return null;
        }
        IEditorPart editor = HandlerUtil.getActiveEditor(event);
        if (editor != null && editor.getEditorInput() instanceof IFileEditorInput input) {
            return input.getFile();
        }
        return null;
    }

    private static IProject selectedProject(ExecutionEvent event) {
        var selection = HandlerUtil.getCurrentSelection(event);
        if (selection instanceof IStructuredSelection items && items.size() == 1
                && items.getFirstElement() instanceof IResource resource) {
            return resource.getProject();
        }
        return null;
    }

    /** Native brief view: read it, copy it, close. Nothing is written. */
    private static final class BriefDialog extends Dialog {
        private final String projectName;
        private final IFile file;
        private final CodeTeamPatterns library;
        private final List<CodeTeamPatterns.Mismatch> mismatches;
        private Text briefText;

        BriefDialog(Shell shell, String projectName, IFile file,
                    CodeTeamPatterns library,
                    List<CodeTeamPatterns.Mismatch> mismatches) {
            super(shell);
            this.projectName = projectName;
            this.file = file;
            this.library = library;
            this.mismatches = mismatches;
            setShellStyle(getShellStyle() | SWT.RESIZE);
        }

        @Override protected void configureShell(Shell shell) {
            super.configureShell(shell);
            shell.setText(TITLE);
        }

        @Override protected Control createDialogArea(Composite parent) {
            var area = (Composite) super.createDialogArea(parent);
            area.setLayout(new GridLayout(1, false));

            var intro = new Label(area, SWT.WRAP);
            intro.setText(introText());
            intro.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

            briefText = new Text(area, SWT.MULTI | SWT.READ_ONLY | SWT.BORDER
                    | SWT.V_SCROLL | SWT.H_SCROLL);
            briefText.setText(bodyText());
            var briefData = new GridData(SWT.FILL, SWT.FILL, true, true);
            briefData.heightHint = 320;
            briefText.setLayoutData(briefData);
            return area;
        }

        private String introText() {
            if (library.isEmpty()) {
                return "Project " + projectName + " has no team pattern library yet. "
                        + "Create a " + CodeTeamPatterns.FILE_NAME + " file in the "
                        + "project root, like the starter below, and this command "
                        + "turns it into a brief for an AI assistant. Nothing is "
                        + "written for you.";
            }
            return "Give this brief to an AI assistant before it writes code for "
                    + projectName + ", so the code arrives in your team's style. "
                    + "The brief is guidance you carry — the IDE makes no model "
                    + "call, and sign-off is still required.";
        }

        private String bodyText() {
            var text = new StringBuilder();
            if (library.isEmpty()) {
                text.append(CodeTeamPatterns.starterExample());
            } else {
                text.append(library.brief());
            }
            if (!mismatches.isEmpty() && file != null) {
                text.append("\nIn ").append(file.getProjectRelativePath())
                        .append(", the rule scan found:\n");
                for (CodeTeamPatterns.Mismatch mismatch : mismatches) {
                    text.append("- ").append(mismatch.summary()).append("\n");
                }
            }
            if (!library.warnings().isEmpty()) {
                text.append("\nPattern file warnings (nothing was refused):\n");
                for (String warning : library.warnings()) {
                    text.append("- ").append(warning).append("\n");
                }
            }
            return text.toString();
        }

        @Override protected Point getInitialSize() {
            return new Point(720, 560);
        }

        @Override protected void createButtonsForButtonBar(Composite parent) {
            Button copy = createButton(parent, IDialogConstants.CLIENT_ID + 1,
                    library.isEmpty() ? "Copy starter example" : "Copy brief", false);
            copy.addSelectionListener(new SelectionAdapter() {
                @Override public void widgetSelected(SelectionEvent event) {
                    copyToClipboard();
                }
            });
            createButton(parent, IDialogConstants.CANCEL_ID,
                    IDialogConstants.CLOSE_LABEL, true);
        }

        private void copyToClipboard() {
            String text = library.isEmpty()
                    ? CodeTeamPatterns.starterExample() : library.brief();
            var clipboard = new Clipboard(Display.getCurrent());
            try {
                clipboard.setContents(new Object[] {text},
                        new Transfer[] {TextTransfer.getInstance()});
            } finally {
                clipboard.dispose();
            }
        }
    }
}
