// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeExplainBack;
import io.github.niwantha33.zew.core.CodeFinding;
import io.github.niwantha33.zew.core.CodeRuleEngine;
import io.github.niwantha33.zew.core.CodeSignoffGate;
import java.util.ArrayList;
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
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IFileEditorInput;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.handlers.HandlerUtil;

/**
 * Sign-off command: review the AI-written ranges of one C/C++ file or
 * a whole Zephyr project, and sign off the ones a human has reviewed.
 *
 * <p>For one file, each unsigned AI-written range is presented in turn
 * with its explain-back question — one question about the riskiest
 * thing in that range, derived from the rule scan — and the human's
 * answer is recorded with the sign-off. Cancelling stops the round;
 * what was already signed stays signed. The command works on the
 * saved file, so save first: a sign-off is bound to the saved
 * content, and editing the code afterwards invalidates it.</p>
 *
 * <p>For a project, the command only reports: which files have
 * AI-written code that is not signed off. Signing is per file, in the
 * file, where the human can read the code. The question is not a quiz
 * and the answer is not graded — any non-empty answer counts; what
 * matters is that a named human read the range and owned it.</p>
 */
public final class CodeSignoffHandler extends AbstractHandler {
    private static final String TITLE = "Sign off AI-written code";

    @Override public Object execute(ExecutionEvent event) throws ExecutionException {
        Object target = selectedTarget(event);
        if (target instanceof IFile file) {
            if (!CodeRuleMarkers.isSourceFile(file.getName())
                    || !CodeRuleCheck.isZephyrProject(file.getProject())) {
                throw new ExecutionException(
                        "Select a C/C++ source file in a Zephyr project to sign off.");
            }
            signFile(event, file);
            return null;
        }
        if (target instanceof IProject project) {
            if (!CodeRuleCheck.isZephyrProject(project)) {
                throw new ExecutionException("Select a Zephyr project to sign off.");
            }
            signoffProject(event, project);
            return null;
        }
        throw new ExecutionException(
                "Select a C/C++ source file or a Zephyr project, then sign off again.");
    }

    /**
     * A context-menu target wins. Otherwise the open editor's file is
     * the target. Same selection as the Scan command, so the two
     * commands agree about what they act on.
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

    private static void signFile(ExecutionEvent event, IFile file) throws ExecutionException {
        signFile(HandlerUtil.getActiveShell(event), file);
    }

    /** Local notes only; Studio validates its selected source before invoking this workflow. */
    static void signFile(Shell shell, IFile file) throws ExecutionException {
        CodeRuleEngine.Report report;
        CodeSignoffGate.Verdict verdict;
        try {
            report = CodeRuleCheck.checkFile(file);
            verdict = CodeSignoffCheck.gateFor(file, report);
        } catch (Exception error) {
            throw new ExecutionException("Could not check " + file.getProjectRelativePath()
                    + ": " + error.getMessage(), error);
        }
        if (verdict == null) {
            throw new ExecutionException("Could not check " + file.getProjectRelativePath() + ".");
        }
        if (verdict.ranges().isEmpty()) {
            MessageDialog.openInformation(shell, TITLE, verdict.summary() + "\n\nLocal range review only; not authenticated approval or merge/flash authorization.");
            return;
        }
        int signed = 0;
        int failed = 0;
        String signer = CodeSignoffCheck.currentSigner();
        for (CodeSignoffGate.RangeVerdict range : verdict.ranges()) {
            if (range.status() != CodeSignoffGate.RangeStatus.UNSIGNED) continue;
            String question = CodeExplainBack.questionFor(findingsIn(report, range));
            String message = rangeLabel(range) + " has no sign-off yet.\n\n"
                    + "Explain it back — in your own words:\n" + question
                    + "\n\nThis is not a quiz and the answer is not graded. "
                    + "It records your explanation before you take "
                    + "responsibility for it.";
            var dialog = new InputDialog(shell, TITLE, message, "",
                    text -> CodeExplainBack.acceptsAnswer(text)
                            ? null : "Please write one line about the code.");
            if (dialog.open() != Window.OK) break;
            if (CodeSignoffCheck.sign(file, range.firstLine(), range.lastLine(),
                    signer, question, dialog.getValue())) {
                signed++;
            } else {
                failed++;
            }
        }
        CodeSignoffGate.Verdict finalVerdict;
        try {
            finalVerdict = CodeSignoffCheck.gateFor(file, CodeRuleCheck.checkFile(file));
        } catch (Exception error) {
            throw new ExecutionException("Could not re-check " + file.getProjectRelativePath()
                    + ": " + error.getMessage(), error);
        }
        String result = finalVerdict == null ? verdict.summary() : finalVerdict.summary();
        if (signed > 0 || failed > 0) {
            result += "\n\nSigned " + signed + (signed == 1 ? " range" : " ranges")
                    + (failed == 0 ? "." : "; " + failed + " could not be recorded — "
                            + "save the file and try again.");
        }
        MessageDialog.openInformation(shell, TITLE, result + "\n\nLocal range review only; not authenticated approval or merge/flash authorization.");
    }

    /** Findings of the scan that fall inside one AI-written range. */
    private static List<CodeFinding> findingsIn(CodeRuleEngine.Report report,
                                                CodeSignoffGate.RangeVerdict range) {
        var inRange = new ArrayList<CodeFinding>();
        if (report == null) return inRange;
        for (CodeFinding finding : report.findings()) {
            if (finding.line() >= range.firstLine() && finding.line() <= range.lastLine()) {
                inRange.add(finding);
            }
        }
        return List.copyOf(inRange);
    }

    /** One range in plain words, e.g. "Lines 12-18, AI-written (chatgpt)". */
    private static String rangeLabel(CodeSignoffGate.RangeVerdict range) {
        String label = range.firstLine() == range.lastLine()
                ? "Line " + range.firstLine() : "Lines " + range.firstLine() + "-" + range.lastLine();
        return label + ", AI-written"
                + (range.source().isEmpty() ? "" : " (" + range.source() + ")");
    }

    private static void signoffProject(ExecutionEvent event, IProject project)
            throws ExecutionException {
        var window = HandlerUtil.getActiveWorkbenchWindowChecked(event);
        var job = new WorkspaceJob("Sign-off gate — " + project.getName()) {
            @Override public boolean belongsTo(Object family) {
                return family == CodeRuleScanHandler.FAMILY;
            }

            @Override public IStatus runInWorkspace(IProgressMonitor monitor) {
                try {
                    List<IFile> files = CodeRuleCheck.collectSourceFiles(project, monitor);
                    int blocked = 0;
                    int unsigned = 0;
                    int unproven = 0;
                    int failed = 0;
                    for (IFile file : files) {
                        if (monitor.isCanceled()) return Status.CANCEL_STATUS;
                        try {
                            CodeRuleEngine.Report report = CodeRuleCheck.checkFile(file);
                            CodeSignoffGate.Verdict verdict =
                                    CodeSignoffCheck.gateFor(file, report);
                            if (verdict == null) {
                                failed++;
                                continue;
                            }
                            if (verdict.blocked()) blocked++;
                            unsigned += (int) verdict.unsignedCount();
                            unproven += (int) verdict.unprovenCount();
                        } catch (Exception unreadable) {
                            failed++;
                        }
                    }
                    String summary = "Sign-off gate for " + project.getName() + ": "
                            + files.size() + (files.size() == 1 ? " file" : " files")
                            + " scanned, " + blocked + (blocked == 1 ? " file" : " files")
                            + " have AI-written code that is not signed off ("
                            + unsigned + " unsigned, " + unproven + " unproven). "
                            + "Signing is per file: open a file and use "
                            + "'Sign Off AI-Written Code' to review it."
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
                            if (page != null) page.showView("org.eclipse.ui.views.ProblemView");
                            MessageDialog.openInformation(window.getShell(), TITLE, summary + "\n\nLocal range review only; not authenticated approval or merge/flash authorization.");
                        } catch (Exception ignored) {
                            // The summary is advisory; the gate state is in the sidecars.
                        }
                    });
                    return Status.OK_STATUS;
                } catch (Exception error) {
                    return new Status(IStatus.ERROR, Activator.ID,
                            "Could not check sign-off for project " + project.getName() + ": "
                                    + error.getMessage(), error);
                }
            }
        };
        // Project checks read many files; they need the workspace root
        // rule, like the editor refresh job.
        job.setRule(ResourcesPlugin.getWorkspace().getRoot());
        job.setUser(true);
        job.schedule();
    }
}
