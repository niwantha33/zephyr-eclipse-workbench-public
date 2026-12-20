// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeRuleRegistry;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.part.ViewPart;
import org.eclipse.ui.texteditor.ITextEditor;

/** Local-first review workspace. Imports observations, never grants operation authority. */
public final class CodeAssuranceStudioView extends ViewPart {
    public static final String ID = Activator.ID + ".codeAssuranceStudio";
    private static final String WARNING = "Imported evidence is untrusted. Merge and flash authorization: NOT ESTABLISHED.";
    private static final int MAX_HISTORY = 100;
    private Composite body;
    private Label status, summary, reviewStatus;
    private Text search, details, evidenceDetails, history;
    private Table findings, coverage, origins, rights, sources;
    private Combo severity, project;
    private Button importReview, openSource, localReview, scan, openFile, reviewFile;
    private Job active;
    private long generation;
    private boolean closed;
    private CodeAssuranceReviewModel.Report report;
    private CodeAssuranceReviewModel.Review review;
    private List<IProject> projects = List.of();
    private final List<String> events = new ArrayList<>();
    private final CodeRuleRegistry registry = CodeRuleRegistry.v1();

    @Override public void createPartControl(Composite parent) {
        body = new Composite(parent, SWT.NONE);
        parent.setLayout(new GridLayout(1, false));
        body.setLayoutData(fill());
        body.setLayout(new GridLayout(1, false));
        Label heading = label(body, "CODE ASSURANCE  /  HUMAN REVIEW");
        heading.setFont(JFaceResources.getHeaderFont());
        label(body, WARNING);
        Composite actions = row(body, 3);
        button(actions, "Import assurance JSON…", () -> choose(false));
        importReview = button(actions, "Import signed-review result…", () -> choose(true));
        button(actions, "Clear", this::clear);
        status = label(body, "Select a RAC-14 report to begin.");
        summary = label(body, "No evidence loaded.");
        Composite workspace = row(body, 4);
        new Label(workspace, SWT.NONE).setText("Source project");
        project = new Combo(workspace, SWT.READ_ONLY);
        project.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        project.addListener(SWT.Selection, e -> updateActions());
        button(workspace, "Refresh projects", this::refreshProjects);
        scan = button(workspace, "Scan selected file locally", () -> sourceAction(false, true));
        TabFolder tabs = new TabFolder(body, SWT.NONE);
        tabs.setLayoutData(fill());
        createFindings(tab(tabs, "Findings"));
        createSources(tab(tabs, "Sources & scope"));
        createEvidence(tab(tabs, "Policy & coverage"));
        createProvenance(tab(tabs, "Provenance"));
        createReview(tab(tabs, "Human review"));
        refreshProjects();
        updateActions();
    }

    private void createFindings(Composite page) {
        Composite filters = row(page, 4);
        new Label(filters, SWT.NONE).setText("Severity");
        severity = new Combo(filters, SWT.READ_ONLY);
        severity.setItems(new String[] {"All", "Required", "Advisory"});
        severity.select(0);
        severity.addListener(SWT.Selection, e -> showFindings());
        search = new Text(filters, SWT.SEARCH | SWT.ICON_SEARCH | SWT.ICON_CANCEL);
        search.setMessage("Rule, file or rule name");
        search.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        search.addModifyListener(e -> showFindings());
        button(filters, "Reset filters", () -> { severity.select(0); search.setText(""); showFindings(); });
        SashForm split = new SashForm(page, SWT.HORIZONTAL);
        split.setLayoutData(fill());
        findings = table(split, new String[] {"Severity", "Rule", "File", "Line"},
                new int[] {90, 75, 300, 65});
        details = new Text(split, SWT.READ_ONLY | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL | SWT.BORDER);
        split.setWeights(new int[] {65, 35});
        findings.addListener(SWT.Selection, e -> selectionChanged());
        findings.addListener(SWT.DefaultSelection, e -> sourceAction(false, false));
        Composite buttons = row(page, 2);
        openSource = button(buttons, "Open matching source location", () -> sourceAction(false, false));
        localReview = button(buttons, "Local range review…", () -> sourceAction(true, false));
        label(page, "Finding text is redacted in CLI reports. Local scanning can show current guidance; it is not CI evidence.");
    }

    private void createSources(Composite page) {
        label(page, "Review files even when no findings were reported. A lexical observation is not a pass.");
        sources = table(page, new String[] {"File", "Observation state", "Saved content SHA-256"},
                new int[] {330, 170, 400});
        sources.setLayoutData(fill());
        sources.addListener(SWT.Selection, e -> updateActions());
        sources.addListener(SWT.DefaultSelection, e -> fileAction(false));
        Composite actions = row(page, 2);
        openFile = button(actions, "Open matching file", () -> fileAction(false));
        reviewFile = button(actions, "Local range review…", () -> fileAction(true));
        label(page, "Removed paths are listed for review but cannot be opened from current source.");
    }

    private CodeAssuranceReviewModel.Source selectedSource() {
        if (sources == null || sources.isDisposed() || sources.getSelectionCount() != 1) return null;
        Object selected = sources.getSelection()[0].getData();
        return selected instanceof CodeAssuranceReviewModel.Source source ? source : null;
    }

    private void fileAction(boolean sign) {
        var source = selectedSource();
        if (source == null || source.sha256() == null) return;
        sourceAction(new SourceTarget(source.path(), source.sha256(), 1, null), sign, false);
    }

    private void createEvidence(Composite page) {
        label(page, "Coverage describes available observations, not proof of semantic correctness.");
        coverage = table(page, new String[] {"Rule", "Name", "Severity", "Enabled", "Coverage"},
                new int[] {75, 245, 90, 70, 260});
        coverage.setLayoutData(fill());
        evidenceDetails = new Text(page, SWT.READ_ONLY | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL | SWT.BORDER);
        GridData data = new GridData(SWT.FILL, SWT.FILL, true, false);
        data.heightHint = 175;
        evidenceDetails.setLayoutData(data);
    }

    private void createProvenance(Composite page) {
        label(page, "Declared origins are self-reported, not verified authorship. Unknown and stale changes require review.");
        origins = table(page, new String[] {"Path", "Change", "Declared origin", "Evidence state"},
                new int[] {320, 90, 125, 185});
        origins.setLayoutData(fill());
        label(page, "Source rights evidence — recorded metadata, not legal clearance.");
        rights = table(page, new String[] {"Path / summary", "Change", "Rights evidence"},
                new int[] {320, 90, 260});
        rights.setLayoutData(fill());
    }

    private void createReview(Composite page) {
        reviewStatus = label(page, "Independent review not established. Import a RAC-15 verification result for the loaded strict report.");
        label(page, "A matching imported signature claim is not re-verified here and cannot authorize an operation.");
        label(page, "Session activity (not an authenticated or persistent audit trail)");
        button(page, "Refresh review status", () -> { refreshReview(); body.layout(true, true); });
        history = new Text(page, SWT.READ_ONLY | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL | SWT.BORDER);
        history.setLayoutData(fill());
    }

    private void refreshProjects() {
        IProject previous = selectedProject();
        projects = Arrays.stream(ResourcesPlugin.getWorkspace().getRoot().getProjects())
                .filter(CodeRuleCheck::isZephyrProject).sorted(Comparator.comparing(IProject::getName)).toList();
        project.setItems(projects.stream().map(IProject::getName).toArray(String[]::new));
        int index = projects.indexOf(previous);
        if (index >= 0) project.select(index);
        else project.deselectAll();
        updateActions();
    }

    private IProject selectedProject() {
        if (project == null || project.isDisposed()) return null;
        int index = project.getSelectionIndex();
        return index >= 0 && index < projects.size() ? projects.get(index) : null;
    }

    private void choose(boolean reviewOnly) {
        if (reviewOnly && report == null) return;
        FileDialog dialog = new FileDialog(getSite().getShell(), SWT.OPEN);
        dialog.setText(reviewOnly ? "Open RAC-15 review result" : "Open RAC-14 assurance report");
        dialog.setFilterExtensions(new String[] {"*.json", "*.*"});
        String chosen = dialog.open();
        if (chosen == null) return;
        stopJob();
        long token = ++generation;
        var snapshot = report;
        review = null;
        if (!reviewOnly) report = null;
        render();
        status.setText("Reading selected report…");
        Display display = body.getDisplay();
        active = Job.create("Read local code assurance evidence", monitor -> {
            try {
                byte[] bytes;
                try (InputStream input = Files.newInputStream(Path.of(chosen))) {
                    bytes = input.readNBytes(CodeAssuranceReviewModel.MAX_BYTES + 1);
                }
                if (monitor.isCanceled()) return Status.CANCEL_STATUS;
                if (reviewOnly) {
                    var parsed = CodeAssuranceReviewModel.parseReview(bytes, snapshot);
                    display.asyncExec(() -> {
                        if (!current(token)) return;
                        active = null;
                        review = parsed;
                        status.setText("Review result loaded; imported claim only.");
                        event("Imported review result " + parsed.sha256());
                        render();
                    });
                } else {
                    var parsed = CodeAssuranceReviewModel.parseReport(bytes);
                    display.asyncExec(() -> {
                        if (!current(token)) return;
                        active = null;
                        report = parsed;
                        status.setText("Assurance snapshot loaded; not authenticated.");
                        event("Imported assurance report " + parsed.sha256());
                        render();
                    });
                }
                return Status.OK_STATUS;
            } catch (Exception failure) {
                if (!display.isDisposed()) display.asyncExec(() -> {
                    if (!current(token)) return;
                    active = null;
                    review = null;
                    if (!reviewOnly) report = null;
                    status.setText("Report rejected: unreadable, malformed, oversized or unsupported.");
                    event("Report import rejected.");
                    render();
                });
                return Status.OK_STATUS;
            }
        });
        active.setUser(true);
        active.schedule();
        updateActions();
    }

    private boolean current(long token) {
        return !closed && body != null && !body.isDisposed() && generation == token;
    }

    private void stopJob() {
        if (active != null) active.cancel();
        active = null;
    }

    private void clear() {
        ++generation;
        stopJob();
        report = null;
        review = null;
        status.setText("Evidence cleared.");
        event("Cleared evidence snapshot.");
        render();
    }

    private void render() {
        if (body.isDisposed()) return;
        sources.removeAll();
        coverage.removeAll();
        origins.removeAll();
        rights.removeAll();
        if (report == null) {
            summary.setText("No evidence loaded.");
            evidenceDetails.setText("");
        } else {
            long required = report.findings().stream().filter(f -> f.severity().equals("REQUIRED")).count();
            long unknown = report.sources().stream().filter(s -> !s.state().equals("lexical-observation")).count();
            summary.setText(report.profile().toUpperCase(Locale.ROOT) + "  |  Report: " + report.verdict()
                    + "  |  Required: " + required + "  |  Advisory: " + (report.findings().size() - required)
                    + "  |  Partial/unassessed/truncated files: " + unknown);
            for (var item : report.sources()) {
                TableItem row = add(sources, item.path(), item.state(), item.sha256());
                row.setData(item);
            }
            for (String path : report.removed()) add(sources, path, "removed", "");
            for (var item : report.coverage()) add(coverage, item.rule(), ruleName(item.rule()), item.severity(),
                    item.enabled() ? "Yes" : "No", item.state());
            evidenceDetails.setText("Commit: " + report.commit() + "\nBase: " + display(report.base())
                    + "\nPolicy SHA-256: " + report.policy() + "\nReport SHA-256: " + report.sha256()
                    + "\nBlockers: " + display(String.join(", ", report.blockers()))
                    + "\nPolicy deviations: " + display(String.join(", ", report.deviations()))
                    + "\nRemoved paths: " + report.removed().size()
                    + "\nSource observations: " + report.sources().size()
                    + "\nAll identities and coverage are imported claims.");
            for (var item : report.origins()) add(origins, item.path(), item.kind(), item.origin(), item.state());
            if (report.origins().isEmpty()) add(origins, "No origin rows", "", "", report.originState());
            for (var item : report.rights()) add(rights, item.path(), item.kind(), item.state());
            if (report.rights().isEmpty()) {
                if (!report.rightsDetailsAvailable()) add(rights, "Per-path evidence unavailable in this report", "", "");
                report.rightsCounts().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                        .forEach(entry -> add(rights, entry.getKey(), "", entry.getValue().toString()));
            }
        }
        showFindings();
        refreshReview();
        updateActions();
        body.layout(true, true);
    }

    private void refreshReview() {
        if (review == null) {
            reviewStatus.setText("Independent review not established. No review result loaded.");
        } else {
            boolean expired = Instant.now().getEpochSecond() >= review.expiresAt();
            reviewStatus.setText("Imported claim: " + display(review.state()) + " / " + display(review.purpose())
                    + " / " + display(review.reviewer()) + "\nEvidence binding: "
                    + (review.matchesReport() ? "Matches imported snapshot" : "MISMATCH")
                    + "  |  " + (expired ? "EXPIRED" : "Expiry not reached at display time")
                    + "\nIndependent approval NOT established by this view.");
        }
    }

    private void showFindings() {
        if (findings == null || findings.isDisposed()) return;
        findings.setRedraw(false);
        try {
            findings.removeAll();
            if (report != null) {
                String needle = search.getText().strip().toLowerCase(Locale.ROOT);
                int filter = severity.getSelectionIndex();
                for (var finding : report.findings()) {
                    if (filter == 1 && !finding.severity().equals("REQUIRED")
                            || filter == 2 && !finding.severity().equals("ADVISORY")) continue;
                    if (!(finding.rule() + " " + finding.path() + " " + ruleName(finding.rule()))
                            .toLowerCase(Locale.ROOT).contains(needle)) continue;
                    TableItem item = add(findings, finding.severity(), finding.rule(), finding.path(),
                            Integer.toString(finding.line()));
                    item.setData(finding);
                }
            }
        } finally {
            findings.setRedraw(true);
        }
        selectionChanged();
    }

    private CodeAssuranceReviewModel.Finding selectedFinding() {
        if (findings == null || findings.isDisposed() || findings.getSelectionCount() != 1) return null;
        Object selected = findings.getSelection()[0].getData();
        return selected instanceof CodeAssuranceReviewModel.Finding finding ? finding : null;
    }

    private void selectionChanged() {
        var finding = selectedFinding();
        if (details != null && !details.isDisposed()) details.setText(finding == null
                ? "Select a finding to inspect its evidence and open the matching source."
                : finding.rule() + " — " + ruleName(finding.rule()) + "\n\nSeverity: " + finding.severity()
                    + "\nPath: " + display(finding.path()) + "\nLine: " + finding.line()
                    + "\nSource SHA-256:\n" + finding.sha256()
                    + "\n\nChoose the matching Zephyr project. Source navigation requires a byte-for-byte saved-file hash match.");
        updateActions();
    }

    private String ruleName(String rule) {
        var def = registry.definition(rule);
        return def == null ? rule : def.name();
    }

    private void updateActions() {
        if (importReview == null || importReview.isDisposed()) return;
        importReview.setEnabled(report != null && active == null);
        boolean selected = active == null && selectedProject() != null && selectedFinding() != null;
        if (openSource != null) openSource.setEnabled(selected);
        if (localReview != null) localReview.setEnabled(selected);
        if (scan != null) scan.setEnabled(selected);
        var source = selectedSource();
        boolean fileSelected = active == null && selectedProject() != null
                && source != null && source.sha256() != null;
        if (openFile != null) openFile.setEnabled(fileSelected);
        if (reviewFile != null) reviewFile.setEnabled(fileSelected);
    }

    private record SourceTarget(String path, String sha256, int line, String rule) {}

    private IFile matchingFile(SourceTarget finding, IProject selected) throws Exception {
        if (!CodeAssuranceReviewModel.safeSourcePath(finding.path()) || !CodeRuleCheck.isZephyrProject(selected))
            throw new IllegalArgumentException("Invalid source selection");
        IFile file = selected.getFile(finding.path());
        if (!file.isAccessible() || file.isLinked(IResource.CHECK_ANCESTORS)
                || file.getLocation() == null || selected.getLocation() == null)
            throw new IllegalArgumentException("Nonlocal or linked source");
        Path root = selected.getLocation().toFile().toPath().toRealPath();
        Path location = file.getLocation().toFile().toPath();
        Path real = location.toRealPath();
        if (!real.startsWith(root) || !Files.isRegularFile(real))
            throw new IllegalArgumentException("Source outside project");
        byte[] bytes;
        try (InputStream in = file.getContents()) { bytes = in.readNBytes(256 * 1024 + 1); }
        if (bytes.length > 256 * 1024 || !CodeAssuranceReviewModel.sha256(bytes).equals(finding.sha256()))
            throw new IllegalArgumentException("Saved source differs from evidence");
        return file;
    }

    private void sourceAction(boolean sign, boolean scanLocally) {
        var finding = selectedFinding();
        var selected = selectedProject();
        if (finding == null || selected == null) return;
        sourceAction(new SourceTarget(finding.path(), finding.sha256(), finding.line(), finding.rule()), sign, scanLocally);
    }

    private void sourceAction(SourceTarget finding, boolean sign, boolean scanLocally) {
        var selected = selectedProject();
        if (active != null || selected == null) return;
        try {
            IFile file = matchingFile(finding, selected);
            IEditorPart editor = IDE.openEditor(getSite().getPage(), file, true);
            if (!(editor instanceof ITextEditor textEditor) || editor.isDirty())
                throw new IllegalArgumentException("Editor unavailable or dirty");
            matchingFile(finding, selected);
            var document = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
            if (document == null || finding.line() > document.getNumberOfLines())
                throw new IllegalArgumentException("Invalid source line");
            var line = document.getLineInformation(finding.line() - 1);
            textEditor.selectAndReveal(line.getOffset(), line.getLength());
            event("Opened matching saved source: " + display(finding.path()));
            if (scanLocally) {
                var local = CodeRuleCheck.checkFile(file);
                var guidance = new ArrayList<String>();
                for (var item : local.findings()) {
                    if (item.ruleId().equals(finding.rule()) && item.line() == finding.line()) {
                        guidance.add(display(item.message()) + "\nSuggested action: " + display(item.fix()));
                    }
                }
                String result = guidance.isEmpty() ? "No matching finding in the current local scan. This does not clear CI evidence."
                        : String.join("\n\n", guidance);
                MessageDialog.openInformation(getSite().getShell(), "Current local scan (advisory)", result);
                event("Local guidance scan for " + finding.rule() + " " + display(finding.path()));
            } else if (sign && MessageDialog.openQuestion(getSite().getShell(), "Local range review",
                    "Record local explain-back notes for this saved file? This is not independent approval.")) {
                matchingFile(finding, selected);
                CodeSignoffHandler.signFile(getSite().getShell(), file);
                event("Opened local range-review workflow; no authenticated approval recorded by Studio.");
            }
        } catch (Exception failure) {
            MessageDialog.openWarning(getSite().getShell(), "Source not verified",
                    "Select the matching local project and saved source. Linked, changed, dirty or unavailable files cannot be reviewed from this snapshot.");
            event("Source navigation/review unavailable.");
        }
        refreshReview();
    }

    private void event(String message) {
        if (events.size() == MAX_HISTORY) events.remove(0);
        events.add(Instant.now() + "  " + display(message));
        if (history != null && !history.isDisposed()) history.setText(String.join("\n", events));
    }

    private static String display(String value) { return CodeAssuranceReviewModel.display(value); }
    private static Composite row(Composite parent, int columns) {
        Composite composite = new Composite(parent, SWT.NONE);
        composite.setLayout(new GridLayout(columns, false));
        composite.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        return composite;
    }
    private static Label label(Composite parent, String value) {
        Label label = new Label(parent, SWT.WRAP);
        label.setText(value);
        label.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        return label;
    }
    private static Button button(Composite parent, String caption, Runnable action) {
        Button button = new Button(parent, SWT.PUSH);
        button.setText(caption);
        button.addListener(SWT.Selection, e -> action.run());
        return button;
    }
    private static Composite tab(TabFolder folder, String title) {
        TabItem item = new TabItem(folder, SWT.NONE);
        item.setText(title);
        Composite page = new Composite(folder, SWT.NONE);
        page.setLayout(new GridLayout(1, false));
        item.setControl(page);
        return page;
    }
    private static Table table(Composite parent, String[] names, int[] widths) {
        Table table = new Table(parent, SWT.BORDER | SWT.FULL_SELECTION | SWT.SINGLE | SWT.H_SCROLL | SWT.V_SCROLL);
        table.setHeaderVisible(true);
        table.setLinesVisible(true);
        for (int i = 0; i < names.length; i++) {
            TableColumn column = new TableColumn(table, SWT.NONE);
            column.setText(names[i]);
            column.setWidth(widths[i]);
        }
        return table;
    }
    private static TableItem add(Table table, String... columns) {
        TableItem item = new TableItem(table, SWT.NONE);
        item.setText(Arrays.stream(columns).map(CodeAssuranceStudioView::display).toArray(String[]::new));
        return item;
    }
    private static GridData fill() { return new GridData(SWT.FILL, SWT.FILL, true, true); }

    @Override public void setFocus() { if (search != null && !search.isDisposed()) search.setFocus(); }
    @Override public void dispose() {
        closed = true;
        ++generation;
        stopJob();
        report = null;
        review = null;
        events.clear();
        super.dispose();
    }
}
