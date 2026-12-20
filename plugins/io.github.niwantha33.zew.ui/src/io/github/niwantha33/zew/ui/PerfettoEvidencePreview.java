// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.ProcessRunner;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.eclipse.core.resources.IProject;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.ProgressMonitorDialog;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;

/** Local preview of ECO-03; no converter, viewer, network or target invocation. */
final class PerfettoEvidencePreview {
    private static final List<String> TOOLS = List.of("perfetto_handoff.py",
            "semantic_trace.py", "zephyr_ctf_binary.py", "causal_drift.py");

    private PerfettoEvidencePreview() {}

    static void open(Shell shell, IProject project, Path trace,
            long tag, long periodUs, long deadlineUs) {
        if (project == null || !project.isAccessible() || trace == null) {
            MessageDialog.openError(shell, "Perfetto evidence", "Select an accessible project and saved CTF first.");
            return;
        }
        if (!MessageDialog.openConfirm(shell, "Local Perfetto evidence",
                "Select an existing upstream Perfetto export, original capture ELF and saved design. "
                + "Provide the recorded capture ELF hash and explicit design thread UUID. "
                + "No converter or viewer is started; only original CTF marker timing is evaluated. "
                + "Optional thread ID, anchor and WCET fields in Task Drift are not used in this receipt."))
            return;
        String export = choose(shell, "Select existing native Perfetto export", "*.json");
        if (export == null) return;
        String elf = choose(shell, "Select original capture ELF", "*.elf");
        if (elf == null) return;
        String design = choose(shell, "Select saved system design", "*.zewsystem");
        if (design == null) return;
        var hash = new InputDialog(shell, "Capture ELF identity",
                "Enter the SHA-256 recorded at capture time (not a hash calculated now).",
                "", value -> value.matches("[0-9a-f]{64}") ? null : "Enter 64 lowercase hexadecimal digits.");
        if (hash.open() != Window.OK) return;
        var node = new InputDialog(shell, "Design thread association",
                "Enter the explicit UUID of the saved design thread. The association is not independently verified.",
                "", value -> validUuid(value) ? null : "Enter a canonical thread UUID.");
        if (node.open() != Window.OK) return;
        String expectedHash = hash.getValue();
        String uuid = node.getValue();
        var result = new AtomicReference<ProcessRunner.Result>();
        try {
            new ProgressMonitorDialog(shell).run(true, true, monitor -> {
                monitor.beginTask("Analyzing original CTF evidence locally", -1);
                try {
                    var settings = ProjectContext.settings(project);
                    String python = settings.getProperty("python", "");
                    if (python.isBlank() || !Path.of(python).isAbsolute()
                            || !Files.isRegularFile(Path.of(python)))
                        throw new IOException("Selected managed Python is missing.");
                    Path ctf = Files.isDirectory(trace.resolve("ctf")) ? trace.resolve("ctf") : trace;
                    Path staged = Files.createTempDirectory("zew-perfetto-evidence-");
                    try {
                        for (String name : TOOLS) {
                            if (monitor.isCanceled()) throw new InterruptedException();
                            var entry = Activator.getDefault().getBundle().getEntry("tools/rtos_analysis/" + name);
                            if (entry == null) throw new IOException("Missing installed trace helper.");
                            try (var input = entry.openStream()) {
                                Files.copy(input, staged.resolve(name));
                            }
                        }
                        var command = TracePythonLaunch.command(python, staged.resolve("perfetto_handoff.py"),
                                "--ctf", ctf.toAbsolutePath().normalize().toString(),
                                "--elf", elf, "--export", export, "--design", design,
                                "--expected-elf-sha256", expectedHash, "--thread-uuid", uuid,
                                "--tag", Long.toString(tag), "--period-us", Long.toString(periodUs),
                                "--deadline-us", Long.toString(deadlineUs), "--summary-only");
                        var run = new ProcessRunner().run(command, staged, Duration.ofSeconds(45),
                                monitor::isCanceled, ignored -> {}, ProjectContext.environment(settings));
                        if (monitor.isCanceled()) throw new InterruptedException();
                        if (run.truncated() || (run.exitCode() != 0 && run.exitCode() != 3))
                            throw new IOException("Evidence rejected or incomplete output.");
                        result.set(run);
                    } finally {
                        try (var paths = Files.walk(staged)) {
                            for (Path path : paths.sorted(Comparator.reverseOrder()).toList())
                                Files.deleteIfExists(path);
                        }
                    }
                } catch (Exception failure) {
                    if (monitor.isCanceled() || failure instanceof InterruptedException)
                        throw new InterruptedException();
                    throw new InvocationTargetException(failure);
                } finally {
                    monitor.done();
                }
            });
        } catch (InterruptedException cancelled) {
            return;
        } catch (InvocationTargetException failure) {
            MessageDialog.openError(shell, "Perfetto evidence",
                    "Import failed. Check the original CTF, capture ELF identity, export, design and managed Python.");
            return;
        }
        if (result.get() != null && !shell.isDisposed())
            new Preview(shell, result.get()).open();
    }

    private static boolean validUuid(String value) {
        try { return value.length() == 36 && UUID.fromString(value).toString().equals(value); }
        catch (IllegalArgumentException invalid) { return false; }
    }

    private static String choose(Shell shell, String title, String extension) {
        FileDialog dialog = new FileDialog(shell, SWT.OPEN);
        dialog.setText(title);
        dialog.setFilterExtensions(new String[] {extension, "*"});
        return dialog.open();
    }

    private static final class Preview extends TitleAreaDialog {
        private final ProcessRunner.Result result;
        Preview(Shell shell, ProcessRunner.Result result) {
            super(shell);
            this.result = result;
            setShellStyle(getShellStyle() | SWT.RESIZE);
        }

        @Override protected Control createDialogArea(Composite parent) {
            setTitle("Perfetto handoff — original CTF timing");
            setMessage((result.exitCode() == 3 ? "Timing unavailable or incomplete. " : "Historical observation. ")
                    + "Export association and design mapping are user-declared; no schedulability guarantee.");
            Composite area = (Composite) super.createDialogArea(parent);
            Text text = new Text(area, SWT.BORDER | SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL);
            GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
            data.widthHint = 820;
            data.heightHint = 520;
            text.setLayoutData(data);
            text.setText(result.output());
            return area;
        }
    }
}
