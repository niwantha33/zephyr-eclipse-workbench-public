// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeHumanize;
import io.github.niwantha33.zew.core.CodeOrigin;
import io.github.niwantha33.zew.core.CodeProvenance;
import io.github.niwantha33.zew.core.CodeRuleEngine;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IFileEditorInput;
import org.eclipse.ui.handlers.HandlerUtil;

/**
 * Humanize command: preview deterministic coaching changes for AI-written
 * code and apply only the changes the human accepts.
 *
 * <p>The command works on the saved file, like Scan and Sign Off. It never
 * guesses provenance: only HP-03/HP-04/REL-01 findings on AI-accepted
 * lines become proposals. Applying a proposal does not make the code
 * human-written; the inserted lines stay AI-written in provenance, any earlier sign-off goes
 * stale with the changed content, and sign-off is still required.</p>
 */
public final class CodeHumanizeHandler extends AbstractHandler {
    private static final String TITLE = "Humanize AI-written code";

    @Override public Object execute(ExecutionEvent event) throws ExecutionException {
        IFile file = selectedFile(event);
        if (file == null || !CodeRuleMarkers.isSourceFile(file.getName())
                || !CodeRuleCheck.isZephyrProject(file.getProject())) {
            throw new ExecutionException(
                    "Select a C/C++ source file in a Zephyr project to Humanize.");
        }
        humanize(HandlerUtil.getActiveShell(event), file);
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

    private static void humanize(Shell shell, IFile file) throws ExecutionException {
        String original;
        CodeRuleEngine.Report report;
        CodeProvenance provenance;
        try {
            original = CodeRuleCheck.readSavedContent(file);
            report = CodeRuleCheck.checkFile(file);
            provenance = CodeProvenanceFiles.provenanceFor(file);
        } catch (Exception error) {
            throw new ExecutionException("Could not check " + file.getProjectRelativePath()
                    + ": " + error.getMessage(), error);
        }

        CodeHumanize.Plan plan = CodeHumanize.propose(
                report.file(), original, report.findings(), provenance);
        if (plan.isEmpty()) {
            MessageDialog.openInformation(shell, TITLE,
                    "No safe Humanize changes for " + file.getProjectRelativePath() + ".\n\n"
                    + "Humanize only coaches HP-03 magic numbers, HP-04 "
                    + "why-comments and REL-01 return checks on lines recorded "
                    + "as AI-written. Unknown, "
                    + "typed and pasted lines are left alone.");
            return;
        }

        var dialog = new PreviewDialog(shell, plan);
        if (dialog.open() != Window.OK) return;
        Set<String> selected = dialog.selectedIds();
        if (selected.isEmpty()) {
            MessageDialog.openInformation(shell, TITLE, "No Humanize changes selected.");
            return;
        }

        try {
            String current = CodeRuleCheck.readSavedContent(file);
            if (!current.equals(original)) {
                throw new ExecutionException(
                        "The file changed while the preview was open. Save it and run Humanize again.");
            }
            String updated = plan.apply(selected).orElseThrow(() ->
                    new ExecutionException("The selected changes no longer match the saved file."));
            byte[] bytes = updated.getBytes(StandardCharsets.UTF_8);
            if (CodeRuleMarkers.tooLarge(bytes.length)) {
                throw new ExecutionException("The Humanized file would pass the "
                        + CodeRuleMarkers.MAX_FILE_BYTES + " byte check limit.");
            }
            try (var in = new ByteArrayInputStream(bytes)) {
                file.setContents(in, IFile.KEEP_HISTORY, new NullProgressMonitor());
            }
            recordInsertedLines(file, provenance, plan, selected);
            CodeRuleCheck.publish(file, CodeRuleCheck.checkFile(file),
                    new NullProgressMonitor());
        } catch (ExecutionException error) {
            throw error;
        } catch (Exception error) {
            throw new ExecutionException("Could not Humanize " + file.getProjectRelativePath()
                    + ": " + error.getMessage(), error);
        }

        MessageDialog.openInformation(shell, TITLE,
                "Applied " + selected.size() + (selected.size() == 1 ? " change" : " changes")
                + " to " + file.getProjectRelativePath() + ".\n\n"
                + "Rename any HUMANIZE_TODO_VALUE constants and replace TODO(why) "
                + "placeholders with the real reason. The code stays AI-written "
                + "in provenance, and sign-off is still required.");
    }

    /**
     * Inserted define/comment lines are a tool transform of AI-written code,
     * not human typing. Record them as AI-written and shift later ranges;
     * replaced lines keep their existing AI-written range.
     */
    private static void recordInsertedLines(IFile file, CodeProvenance provenance,
                                            CodeHumanize.Plan plan, Set<String> selected) {
        List<CodeHumanize.Insertion> insertions = new ArrayList<>();
        for (CodeHumanize.Change change : plan.changes()) {
            if (selected.contains(change.id())) insertions.addAll(change.insertions());
        }
        insertions.sort(Comparator.comparingInt(CodeHumanize.Insertion::beforeLine).reversed());
        for (CodeHumanize.Insertion insertion : insertions) {
            provenance.applyEdit(insertion.beforeLine(), insertion.beforeLine() - 1, 1,
                    CodeOrigin.AI_ACCEPTED, "humanize");
        }
        if (!insertions.isEmpty()) {
            CodeProvenanceFiles.saveFile(file.getProject(),
                    file.getProjectRelativePath().toPortableString(), provenance);
        }
    }

    /** Native preview: tick each change, read its diff, then apply. */
    private static final class PreviewDialog extends Dialog {
        private final CodeHumanize.Plan plan;
        private Table table;
        private Text preview;
        private Set<String> selectedIds = Set.of();

        PreviewDialog(Shell shell, CodeHumanize.Plan plan) {
            super(shell);
            this.plan = plan;
            setShellStyle(getShellStyle() | SWT.RESIZE);
        }

        Set<String> selectedIds() {
            return selectedIds;
        }

        @Override protected void configureShell(Shell shell) {
            super.configureShell(shell);
            shell.setText(TITLE);
        }

        @Override protected Control createDialogArea(Composite parent) {
            var area = (Composite) super.createDialogArea(parent);
            area.setLayout(new GridLayout(1, false));

            var intro = new Label(area, SWT.WRAP);
            intro.setText("Tick the coaching changes to apply to the saved file. "
                    + "Nothing is written until you choose Apply selected. "
                    + "Humanized code stays AI-written and still needs sign-off.");
            intro.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

            table = new Table(area, SWT.CHECK | SWT.BORDER | SWT.V_SCROLL);
            table.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
            for (CodeHumanize.Change change : plan.changes()) {
                var item = new TableItem(table, SWT.NONE);
                item.setText(change.title());
                item.setData(change.id());
                item.setChecked(true);
            }
            table.addSelectionListener(new SelectionAdapter() {
                @Override public void widgetSelected(SelectionEvent event) {
                    refreshPreview();
                }
            });

            preview = new Text(area, SWT.MULTI | SWT.READ_ONLY | SWT.BORDER
                    | SWT.V_SCROLL | SWT.H_SCROLL);
            var previewData = new GridData(SWT.FILL, SWT.FILL, true, true);
            previewData.heightHint = 220;
            preview.setLayoutData(previewData);
            refreshPreview();
            return area;
        }

        @Override protected Point getInitialSize() {
            return new Point(760, 560);
        }

        @Override protected void createButtonsForButtonBar(Composite parent) {
            createButton(parent, IDialogConstants.CANCEL_ID,
                    IDialogConstants.CANCEL_LABEL, false);
            Button apply = createButton(parent, IDialogConstants.OK_ID,
                    "Apply selected", true);
            apply.setEnabled(true);
        }

        @Override protected void okPressed() {
            selectedIds = currentSelection();
            super.okPressed();
        }

        private Set<String> currentSelection() {
            var selected = new LinkedHashSet<String>();
            if (table == null || table.isDisposed()) return selected;
            for (TableItem item : table.getItems()) {
                if (item.getChecked()) selected.add((String) item.getData());
            }
            return selected;
        }

        private void refreshPreview() {
            if (preview == null || preview.isDisposed()) return;
            String text = plan.preview(currentSelection());
            preview.setText(text.isEmpty() ? "No changes selected." : text);
        }
    }
}
