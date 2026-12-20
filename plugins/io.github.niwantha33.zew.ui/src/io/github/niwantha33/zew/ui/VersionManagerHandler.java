// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.jface.wizard.WizardDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.ui.console.ConsolePlugin;
import org.eclipse.ui.console.IConsole;
import org.eclipse.ui.console.MessageConsole;
import io.github.niwantha33.zew.core.ProcessEnvironment;
import io.github.niwantha33.zew.core.ProcessRunner;

/** Explicit local installation selection; recorded inventory is not live qualification. */
public final class VersionManagerHandler extends AbstractHandler {
    private static final AtomicBoolean ACTIVE = new AtomicBoolean();
    static boolean isOperationActive() { return ACTIVE.get(); }
    private static final String PREFIX = "ZEW_PROFILE_RESULT\t";
    static final List<String> HELPERS = List.of("version_manager.py", "release_profile_lock.py",
            "release_profile_install.py", "release_runtime.py", "release_sdk.py",
            "release_qualification.py", "release_sources.py", "project_versions.py",
            "installation_lifecycle.py", "setup.py", "setup-lock.json", "profile_sitecustomize.py", "profile_pipeline.py", "profile_registration.py",
            "sdk_compatibility.py", "legacy-sdk-catalog.json", "release_acquisition.py", "qualification_evidence.py", "guided_install.py");
    private record Installation(Path root, String release, String state, boolean linux) {}

    private static Path plain(Path path) throws IOException {
        if (!path.isAbsolute() || !path.normalize().equals(path) ||
                !path.toRealPath().equals(path.toRealPath(LinkOption.NOFOLLOW_LINKS)))
            throw new IOException("Linked or unresolved installation path.");
        for (Path part = path; part != null; part = part.getParent()) {
            if (Files.isSymbolicLink(part)) throw new IOException("Linked installation path.");
        }
        return path.toRealPath();
    }

    private static String marker(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return "";
        plain(path);
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = input.readNBytes(129);
            if (data.length > 128) return "";
            return new String(data, StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    private static Installation inspect(Path path) throws IOException {
        Path root = plain(path);
        String value = marker(root.resolve(".zew-managed"));
        if (value.equals("first-build-win-x64-v1\n"))
            return new Installation(root, "v4.4.0", "Starter marker — not reverified", false);
        boolean linux = value.startsWith("source-only-linux-x64-v1:");
        String prefix = linux ? "source-only-linux-x64-v1:" : "source-only-win-x64-v1:";
        if (!value.startsWith(prefix) || !value.endsWith("\n")) return null;
        String tag = value.substring(prefix.length(), value.length() - 1);
        if (!ParallelSourceSetupHandler.stableRelease(tag)) return null;
        String state = marker(root.resolve("workspace/.zew-source-ready")).equals("SOURCE_VERIFIED_ONLY\n")
                ? "Source marker — not reverified" : "Incomplete source setup";
        return new Installation(root, tag, linux ? "Linux CLI — " + state : state, linux);
    }

    static boolean validDigest(String digest) {
        return digest != null && digest.matches("[0-9a-f]{64}");
    }

    private static String field(String json, String name) {
        var values = MemoryProfilerJson.parseFields(json).stream()
                .filter(row -> row.field().equals(name)).toList();
        if (values.size() != 1) throw new IllegalArgumentException("Missing or ambiguous " + name);
        return MemoryProfilerJson.unquote(values.getFirst().rawValue());
    }

    @Override public Object execute(ExecutionEvent event) {
        new ManagerDialog(HandlerUtil.getActiveShell(event)).open();
        return null;
    }

    private static final class ManagerDialog extends TitleAreaDialog {
        private Table table;
        private Text details;
        private Label status;
        private Button browse, install, guided, audit, review, maintenance, acquireReview, acquire, checksums;
        private final List<Button> stages = new ArrayList<>();
        private Installation selected;
        private String approved, acquisitionApproved;
        private boolean busy;
        ManagerDialog(Shell shell) {
            super(shell);
            setShellStyle(getShellStyle() | SWT.RESIZE);
            setHelpAvailable(false);
        }
        @Override protected Point getInitialSize() { return new Point(960, 720); }
        @Override protected Control createDialogArea(Composite parent) {
            Composite main = (Composite) super.createDialogArea(parent);
            setTitle("Zephyr Version Manager");
            setMessage("Manage separate version-owned installations. Recorded markers are not live build verification.");
            Composite grid = new Composite(main, SWT.NONE);
            grid.setLayout(new GridLayout(2, false));
            grid.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
            browse = new Button(grid, SWT.PUSH);
            browse.setText("Select installations folder...");
            browse.addListener(SWT.Selection, e -> {
                DirectoryDialog picker = new DirectoryDialog(getShell());
                picker.setMessage("Choose a parent folder containing managed installations, or one managed root.");
                String folder = picker.open();
                if (folder != null) populate(Path.of(folder).toAbsolutePath().normalize());
            });
            install = new Button(grid, SWT.PUSH);
            install.setText("Install new release...");
            install.addListener(SWT.Selection, e -> {
                if (java.io.File.separatorChar == '/') {
                    MessageDialog.openInformation(getShell(), "Native Linux installation",
                            "Use scripts/linux_version_manager.py from the trusted Workbench checkout. See docs/VERSION_MANAGER_IMPLEMENTATION_PLAN.md. Linux Eclipse build activation is not yet qualified.");
                } else new WizardDialog(getShell(), new SetupWizard()).open();
            });
            table = new Table(grid, SWT.BORDER | SWT.FULL_SELECTION | SWT.SINGLE | SWT.V_SCROLL);
            table.setHeaderVisible(true); table.setLinesVisible(true);
            GridData td = new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1);
            td.heightHint = 140; table.setLayoutData(td);
            for (String[] col : new String[][] {{"Release", "100"}, {"Recorded state", "260"}, {"Installation root", "490"}}) {
                TableColumn header = new TableColumn(table, SWT.LEFT);
                header.setText(col[0]); header.setWidth(Integer.parseInt(col[1]));
            }
            table.addListener(SWT.Selection, e -> {
                selected = table.getSelectionCount() == 1 ? (Installation) table.getSelection()[0].getData() : null;
                approved = null; acquisitionApproved = null;
                details.setText(selected == null ? "" : selected.root() + "\n" + selected.state()
                        + (selected.linux() ? "\n\nUse trusted checkout scripts/linux_version_manager.py and scripts/linux_version_maintenance.py for Linux installation and offline maintenance. Eclipse build activation is not yet qualified." : ""));
                controls();
            });
            Composite actions = new Composite(grid, SWT.NONE);
            actions.setLayout(new GridLayout(3, false));
            actions.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
            guided = new Button(actions, SWT.PUSH);
            guided.setText("Install / resume selected release");
            guided.addListener(SWT.Selection, e -> run("install-plan", "Install / resume selected release", "ACQUISITION_REVIEW_ONLY"));
            audit = new Button(actions, SWT.PUSH);
            audit.setText("Check source and dependencies");
            audit.addListener(SWT.Selection, e -> run("audit", "Check source and dependencies", "SOURCE_DEPENDENCY_AUDIT"));
            checksums = new Button(actions, SWT.PUSH);
            checksums.setText("Retrieve official SDK checksums");
            checksums.addListener(SWT.Selection, e -> run("sdk-checksums", "Retrieve SDK checksums", "SDK_CHECKSUMS_AVAILABLE"));
            acquireReview = new Button(actions, SWT.PUSH);
            acquireReview.setText("Review required downloads");
            acquireReview.addListener(SWT.Selection, e -> run("acquire-review", "Review downloads", "ACQUISITION_REVIEW_ONLY"));
            acquire = new Button(actions, SWT.PUSH);
            acquire.setText("Download reviewed artifacts");
            acquire.addListener(SWT.Selection, e -> run("acquire", "Download reviewed artifacts", "ARTIFACT_CACHE_VERIFIED"));
            review = new Button(actions, SWT.PUSH);
            review.setText("Review exact profile");
            review.addListener(SWT.Selection, e -> run("review", "Review profile", "PROFILE_REVIEW_ONLY"));
            stage(actions, "Stage packages", "packages", "PACKAGES_STAGED_ONLY");
            stage(actions, "Prepare Python", "runtime", "RUNTIME_VERIFIED_ONLY");
            stage(actions, "Prepare SDK", "sdk", "SDK_PROVISIONED_ONLY");
            stage(actions, "Qualify firmware", "compile", "STARTER_FIRMWARE_BUILT");
            stage(actions, "Prepare and qualify all", "prepare-all", "PROFILE_COMPILE_VERIFIED");
            stage(actions, "Verify existing profile", "verify", "PROFILE_COMPILE_VERIFIED");
            stage(actions, "Register qualified x86 profile", "register", "PROFILE_REGISTERED");
            maintenance = new Button(actions, SWT.PUSH);
            maintenance.setText("Offline repair / uninstall / restore...");
            maintenance.addListener(SWT.Selection, e -> exportMaintenance());
            Label blocked = new Label(grid, SWT.WRAP);
            blocked.setText("Repair, uninstall and restore are performed offline. Export a reference draft and maintenance tools, review all dependencies, then close Eclipse. Registration is explicit, and existing projects are not rebound. No deletion is performed.");
            blocked.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
            status = new Label(grid, SWT.WRAP);
            status.setText("Select a trusted installation. Nothing is executed during discovery.");
            status.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
            details = new Text(grid, SWT.BORDER | SWT.MULTI | SWT.READ_ONLY | SWT.H_SCROLL | SWT.V_SCROLL);
            GridData dd = new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1);
            dd.heightHint = 180; details.setLayoutData(dd);
            controls();
            return main;
        }
        private void stage(Composite parent, String label, String action, String expected) {
            Button button = new Button(parent, SWT.PUSH);
            button.setText(label); stages.add(button);
            button.addListener(SWT.Selection, e -> run(action, label, expected));
        }
        private void controls() {
            if (review == null || review.isDisposed()) return;
            boolean windows = java.io.File.separatorChar == '\\';
            boolean alternate = windows && selected != null && !selected.linux() && !selected.release().equals("v4.4.0");
            browse.setEnabled(!busy); install.setEnabled(!busy); table.setEnabled(!busy);
            guided.setEnabled(!busy && alternate);
            audit.setEnabled(!busy && alternate);
            review.setEnabled(!busy && alternate);
            maintenance.setEnabled(!busy && windows && selected != null && !selected.linux());
            checksums.setEnabled(!busy && alternate);
            acquireReview.setEnabled(!busy && alternate);
            acquire.setEnabled(!busy && alternate && validDigest(acquisitionApproved));
            for (Button stage : stages) stage.setEnabled(!busy && alternate && validDigest(approved));
        }
        private void exportMaintenance() {
            if (selected == null || selected.linux() || busy) return;
            DirectoryDialog picker = new DirectoryDialog(getShell());
            picker.setMessage("Choose an external parent for a new offline maintenance kit.");
            String destination = picker.open();
            if (destination == null) return;
            try {
                Path kit = VersionMaintenanceExport.export(selected.root(), Path.of(destination));
                MessageDialog.openInformation(getShell(), "Offline maintenance kit",
                        "Exported to:\n" + kit + "\n\nRead README.txt and complete the reference inventory. Close Eclipse and all external tools before running maintenance_console.py with independent trusted Python.");
            } catch (Exception failure) {
                MessageDialog.openError(getShell(), "Maintenance export stopped", String.valueOf(failure.getMessage()));
            }
        }

        private void add(Installation item) {
            TableItem row = new TableItem(table, SWT.NONE);
            row.setData(item);
            row.setText(new String[] {item.release(), item.state(), item.root().toString()});
        }
        private void populate(Path chosen) {
            table.removeAll(); selected = null; approved = null; acquisitionApproved = null; details.setText("");
            try {
                Path directory = plain(chosen);
                Installation self = inspect(directory);
                if (self != null) add(self);
                else try (var stream = Files.list(directory)) {
                    for (Path path : stream.limit(200).toList()) {
                        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) continue;
                        try { Installation item = inspect(path); if (item != null) add(item); }
                        catch (IOException ignored) { /* Unreadable or linked child is not trusted. */ }
                    }
                }
                status.setText("Recorded installations: " + table.getItemCount() + " (up to 200 direct children).");
                if (table.getItemCount() == 1) {
                    table.setSelection(0); table.notifyListeners(SWT.Selection, new Event());
                }
            } catch (Exception error) {
                status.setText("Inventory failed: " + error.getMessage());
            }
            controls();
        }
        private void run(String action, String label, String expected) {
            Installation target = selected;
            if (target == null || busy || !review.getEnabled()) return;
            boolean guidedPlan = action.equals("install-plan");
            boolean guidedResolve = action.equals("install-resolve");
            boolean guidedFinish = action.equals("install-finish");
            boolean auditing = action.equals("audit");
            boolean fetchingChecksums = action.equals("sdk-checksums");
            boolean downloading = action.equals("acquire") || action.equals("acquire-review") || guidedPlan || guidedResolve;
            boolean planning = action.equals("review") || action.equals("acquire-review") || fetchingChecksums || auditing || guidedPlan;
            String digest = downloading ? acquisitionApproved : approved;
            if (!planning && !validDigest(digest)) return;
            if (!MessageDialog.openConfirm(getShell(), label,
                    "Installation: " + target.root() + "\nRelease: " + target.release()
                    + (guidedPlan ? "\n\nCheck source and dependencies, then obtain reviewed SDK checksums if needed? No SDK binaries or packages will be installed during this check."
                        : guidedResolve ? "\n\nReviewed acquisition: " + digest + "\nDownload the reviewed artifacts listed in the details and resolve exact dependencies offline?"
                        : guidedFinish ? "\n\nExact profile: " + digest + "\nPrepare or resume the reviewed environment, verify its x86 starter build and register it? Hardware boards are not enabled by this operation."
                        : auditing ? "\n\nCheck exact source, reviewed SDK and direct dependency coverage without downloads or installation?"
                        : fetchingChecksums ? "\n\nUse the exact reviewed SDK hashes or retrieve the official legacy checksum manifest if needed? No SDK binaries will be installed."
                        : downloading ? (planning ? "\n\nReview the exact reviewed catalogue and cached files without downloading?"
                        : "\n\nApproved download plan: " + digest + "\nDownload missing reviewed artifacts from upstream? Existing cache files will not be replaced.")
                        : planning ? "\n\nRun the selected root's trusted managed Python and Git to resolve a cached profile?"
                        : "\n\nApproved profile: " + digest + "\nRun this stage using reviewed local tools? Existing stages are never overwritten.")
                    + "\n\nOnly proceed if you trust this installation. No user project is rebound."))
                return;
            if (SetupWizard.isOperationActive() || WorkbenchHandler.isOperationActive() || ToolsDialog.isOperationActive()
                    || Job.getJobManager().find(ResourcesPlugin.FAMILY_MANUAL_BUILD).length != 0
                    || !ACTIVE.compareAndSet(false, true)) {
                MessageDialog.openInformation(getShell(), "Version Manager busy", "Finish existing setup/build jobs first.");
                return;
            }
            busy = true;
            if (fetchingChecksums || auditing) { approved = null; acquisitionApproved = null; }
            else if (downloading) { approved = null; if (planning) acquisitionApproved = null; }
            else if (planning) approved = null;
            controls(); status.setText(label + " running...");
            var display = getShell().getDisplay();
            Job job = new Job("Zephyr Version Manager — " + label) {
                @Override protected IStatus run(IProgressMonitor monitor) {
                    String response = null; String error = null;
                    Path helperDir = null;
                    String[] backendError = {null};
                    try {
                        Installation checked = inspect(target.root());
                        if (checked == null || checked.linux() || !checked.release().equals(target.release()))
                            throw new IOException("Installation marker changed.");
                        Path python = plain(target.root().resolve("python/python.exe"));
                        Path git = plain(target.root().resolve("git/cmd/git.exe"));
                        if (!python.startsWith(target.root()) || !git.startsWith(target.root())
                                || !Files.isRegularFile(python) || !Files.isRegularFile(git))
                            throw new IOException("Managed bootstrap tools missing or outside root.");
                        helperDir = Files.createTempDirectory("zew-version-manager-");
                        for (String helper : HELPERS) {
                            try (var in = Activator.getDefault().getBundle().getEntry("tools/" + helper).openStream()) {
                                Files.copy(in, helperDir.resolve(helper));
                            }
                        }
                        var command = new ArrayList<>(List.of(python.toString(), "-I", "-B", "-X", "utf8",
                                helperDir.resolve("version_manager.py").toString(), action, "--root", target.root().toString(),
                                "--release", target.release(), "--git", git.toString()));
                        if (!planning) command.addAll(List.of("--approve-profile", digest));
                        var env = new ProcessEnvironment(true);
                        String system = System.getenv("SystemRoot");
                        if (system == null || !Path.of(system).isAbsolute())
                            throw new IOException("Native Windows SystemRoot required.");
                        env.put("PATH", String.join(java.io.File.pathSeparator, python.getParent().toString(),
                                git.getParent().toString(), Path.of(system, "System32").toString(), system));
                        var console = new MessageConsole("Zephyr Version Manager — " + label, null);
                        ConsolePlugin.getDefault().getConsoleManager().addConsoles(new IConsole[]{console});
                        var rows = new ArrayList<String>();
                        Path lockPath = plain(target.root().resolve(".zew-install.lock"));
                        if (!Files.isRegularFile(lockPath)) throw new IOException("Missing managed setup lock.");
                        try (var channel = FileChannel.open(lockPath, StandardOpenOption.READ, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                             var lock = channel.tryLock(); var out = console.newMessageStream()) {
                            if (lock == null) throw new IOException("Setup root is busy.");
                            new ProcessRunner().run(command, helperDir, Duration.ofHours(2), monitor::isCanceled, line -> {
                                if (line.startsWith(PREFIX)) {
                                    if (rows.size() < 2 && line.length() < 1000000) rows.add(line.substring(PREFIX.length()));
                                } else {
                                    out.println(line);
                                    if (line.startsWith("ERROR:")) backendError[0] = line.substring(0, Math.min(2000, line.length()));
                                }
                            }, env).requireSuccess();
                        }
                        if (rows.size() != 1 || !expected.equals(field(rows.getFirst(), "status"))
                                || !target.release().equals(field(rows.getFirst(), "release")))
                            throw new IOException("Missing or unexpected backend result.");
                        String returned = field(rows.getFirst(), auditing ? "audit_sha256" : fetchingChecksums ? "checksum_sha256" : downloading && !guidedResolve ? "acquisition_sha256" : "profile_sha256");
                        if (!validDigest(returned) || (!planning && !(guidedResolve ? digest.equals(field(rows.getFirst(), "acquisition_sha256")) : returned.equals(digest))))
                            throw new IOException("Backend profile identity mismatch.");
                        response = rows.getFirst();
                    } catch (Exception failure) {
                        error = backendError[0] != null ? backendError[0] : failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
                    } finally {
                        if (helperDir != null) {
                            try (var paths = Files.walk(helperDir)) {
                                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList())
                                    Files.deleteIfExists(path);
                            } catch (IOException ignored) { /* Retain temporary helper on cleanup failure. */ }
                        }
                        ACTIVE.set(false);
                    }
                    final String result = response, problem = error;
                    display.asyncExec(() -> {
                        if (status.isDisposed()) return;
                        busy = false;
                        if (result != null && problem == null && !monitor.isCanceled()) {
                            if (fetchingChecksums || auditing) { approved = null; acquisitionApproved = null; }
                            else if (guidedResolve) { approved = field(result, "profile_sha256"); acquisitionApproved = null; }
                            else if (planning && downloading) acquisitionApproved = field(result, "acquisition_sha256");
                            else if (planning) approved = field(result, "profile_sha256");
                            if (action.equals("acquire")) acquisitionApproved = null;
                            var summary = new StringBuilder();
                            for (var row : MemoryProfilerJson.parseFields(result))
                                summary.append(row.field()).append(" = ").append(row.rawValue()).append('\n');
                            details.setText(summary.toString());
                            status.setText(auditing ? field(result, "next_action") : expected + (expected.equals("PROFILE_REGISTERED")
                                    ? " — select explicitly in Project Properties > Zephyr (qemu_x86/atom only)."
                                    : " — no automatic IDE activation."));
                        } else status.setText("Stopped: " + (problem == null ? "cancelled" : problem));
                        controls();
                        if (result != null && problem == null && !monitor.isCanceled() && selected == target) {
                            if (guidedPlan) ManagerDialog.this.run("install-resolve", "Approve download and resolve", "PROFILE_REVIEW_ONLY");
                            else if (guidedResolve) ManagerDialog.this.run("install-finish", "Approve profile and complete installation", "PROFILE_REGISTERED");
                        }
                    });
                    return monitor.isCanceled() ? Status.CANCEL_STATUS : problem == null ? Status.OK_STATUS
                            : new Status(IStatus.ERROR, Activator.ID, "Version Manager: " + problem);
                }
            };
            job.setUser(true); job.schedule();
        }
    }
}
