// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeRuleEngine;
import io.github.niwantha33.zew.core.CodeSignoffGate;
import java.util.List;
import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.resources.WorkspaceJob;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IFileEditorInput;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.handlers.HandlerUtil;

/**
 * Scan command: one C/C++ file or a whole Zephyr project, checked against
 * the project's .zew-rules config. Findings become problem markers, so
 * they show as editor squiggles and in the Problems view; the command
 * then reports the engine's plain-language summary.
 *
 * <p>A single file scans on the UI thread — the implemented rules
 * are fast. A project scans in a background job so a large project never
 * freezes the editor. A file that cannot be read is counted and skipped,
 * never allowed to abort the rest of a project scan.</p>
 */
public final class CodeRuleScanHandler extends AbstractHandler {
    public static final Object FAMILY = new Object();
    private static final String PROBLEMS_VIEW = "org.eclipse.ui.views.ProblemView";
    private static final String TITLE = "Responsible AI Code scan";

    @Override public Object execute(ExecutionEvent event) throws ExecutionException {
        Object target = selectedTarget(event);
        if (target instanceof IFile file) {
            if (!CodeRuleMarkers.isSourceFile(file.getName())
                    || !CodeRuleCheck.isZephyrProject(file.getProject())) {
                throw new ExecutionException(
                        "Select a C/C++ source file in a Zephyr project to scan.");
            }
            scanFile(event, file);
            return null;
        }
        if (target instanceof IProject project) {
            if (!CodeRuleCheck.isZephyrProject(project)) {
                throw new ExecutionException("Select a Zephyr project to scan.");
            }
            scanProject(event, project);
            return null;
        }
        throw new ExecutionException(
                "Select a C/C++ source file or a Zephyr project, then scan again.");
    }

    /**
     * A context-menu target wins. Otherwise the open editor's file is the
     * target. Never turn an explicit unrelated selection into another scan.
     */
    private static Object selectedTarget(ExecutionEvent event) {
        var selection = HandlerUtil.getCurrentSelection(event);
        if (selection instanceof IStructuredSelection items && items.size() == 1) {
            Object first = items.getFirstElement();
            if (first instanceof IFile file) return file;
            if (first instanceof IProject project) return project;
            if (first instanceof IResource resource) return resource.getProject();
        }
        IEditorPart editor = HandlerUtil.getActiveEditor(event);
        if (editor != null && editor.getEditorInput() instanceof IFileEditorInput input) {
            return input.getFile();
        }
        return null;
    }

    private static void scanFile(ExecutionEvent event, IFile file) throws ExecutionException {
        try {
            CodeRuleEngine.Report report = CodeRuleCheck.checkFile(file);
            CodeRuleCheck.publish(file, report, new NullProgressMonitor());
            showProblems(event);
            // The gate reuses this scan: its verdict rides with the summary,
            // so a developer sees rule findings and sign-off state together.
            String message = CodeRuleMarkers.formatReport(report);
            CodeSignoffGate.Verdict gate = CodeSignoffCheck.gateFor(file, report);
            if (gate != null) message += "\n\n" + gate.summary();
            MessageDialog.openInformation(HandlerUtil.getActiveShell(event), TITLE, message + "\n\nREL-03/REL-04/REL-05/HP-05: build evidence required; not evaluated by source scan.\nR-01: committed-source provenance ledger evidence required; not evaluated by source scan.\nR-04: editor origins are not committed-change declarations; run the provenance inventory with an explicit base commit.\nR-05: local range sign-off is not authenticated approval or merge/flash authorization.");
        } catch (Exception error) {
            throw new ExecutionException("Could not scan " + file.getProjectRelativePath()
                    + ": " + error.getMessage(), error);
        }
    }

    private static void scanProject(ExecutionEvent event, IProject project)
            throws ExecutionException {
        var window = HandlerUtil.getActiveWorkbenchWindowChecked(event);
        var job = new WorkspaceJob("Scan Responsible AI Code rules — " + project.getName()) {
            @Override public boolean belongsTo(Object family) {
                return family == FAMILY;
            }

            @Override public IStatus runInWorkspace(IProgressMonitor monitor) {
                try {
                    List<IFile> files = CodeRuleCheck.collectSourceFiles(project, monitor);
                    int findings = 0;
                    int required = 0;
                    int failed = 0;
                    int gateBlocked = 0;
                    for (IFile file : files) {
                        if (monitor.isCanceled()) return Status.CANCEL_STATUS;
                        try {
                            CodeRuleEngine.Report report = CodeRuleCheck.checkFile(file);
                            CodeRuleCheck.publish(file, report, monitor);
                            findings += report.findings().size();
                            required += report.errors().size();
                            CodeSignoffGate.Verdict gate =
                                    CodeSignoffCheck.gateFor(file, report);
                            if (gate != null && gate.blocked()) gateBlocked++;
                        } catch (Exception unreadable) {
                            failed++;
                        }
                    }
                    String summary = CodeRuleMarkers.projectSummary(
                            project.getName(), files.size(), findings, required)
                            + (gateBlocked == 0 ? ""
                                    : " Sign-off gate: " + gateBlocked
                                            + (gateBlocked == 1 ? " file has" : " files have")
                                            + " AI-written code that is not signed off.")
                            + (failed == 0 ? ""
                                    : " " + failed + (failed == 1 ? " file" : " files")
                                            + " could not be read.")
                            + (files.size() >= CodeRuleMarkers.MAX_PROJECT_FILES
                                    ? " Showing the first " + CodeRuleMarkers.MAX_PROJECT_FILES
                                            + " files." : "");
                    Display display = window.getWorkbench().getDisplay();
                    display.asyncExec(() -> {
                        if (display.isDisposed()) return;
                        try {
                            IWorkbenchPage page = window.getActivePage();
                            if (page != null) page.showView(PROBLEMS_VIEW);
                            MessageDialog.openInformation(window.getShell(), TITLE, summary + "\n\nREL-03/REL-04/REL-05/HP-05: build evidence required; not evaluated by source scan.\nR-01: committed-source provenance ledger evidence required; not evaluated by source scan.\nR-04: editor origins are not committed-change declarations; run the provenance inventory with an explicit base commit.\nR-05: local range sign-off is not authenticated approval or merge/flash authorization.");
                        } catch (Exception ignored) {
                            // The scan results are already published as markers.
                        }
                    });
                    return Status.OK_STATUS;
                } catch (Exception error) {
                    return new Status(IStatus.ERROR, Activator.ID,
                            "Could not scan project " + project.getName() + ": "
                                    + error.getMessage(), error);
                }
            }
        };
        // Project scans read many files and publish markers; they need the
        // workspace root rule, like the editor refresh job.
        job.setRule(ResourcesPlugin.getWorkspace().getRoot());
        job.setUser(true);
        job.schedule();
    }

    private static void showProblems(ExecutionEvent event) throws ExecutionException {
        try {
            IWorkbenchWindow window = HandlerUtil.getActiveWorkbenchWindowChecked(event);
            IWorkbenchPage page = window.getActivePage();
            if (page != null) page.showView(PROBLEMS_VIEW);
        } catch (Exception error) {
            throw new ExecutionException("Could not open the Problems view.", error);
        }
    }
}
