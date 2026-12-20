// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.ProcessRunner;
import org.eclipse.core.resources.IProject;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.ProgressMonitorDialog;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/** Explicit local preview of the existing native Twister importer. */
final class TwisterEvidencePreview {
    private TwisterEvidencePreview() {}

    static void open(Shell shell, IProject project) {
        if (project == null || project.getLocation() == null) {
            MessageDialog.openError(shell, "Twister evidence", "Select a local Zephyr project.");
            return;
        }
        String report = select(shell, "Select native Twister report");
        if (report == null) return;
        String mapping = select(shell, "Select explicit requirement-to-thread mapping");
        if (mapping == null) return;
        var result = new AtomicReference<String>();
        try {
            new ProgressMonitorDialog(shell).run(true, true, monitor -> {
                monitor.beginTask("Importing local Twister evidence", -1);
                try {
                    var settings = ProjectContext.settings(project);
                    String python = settings.getProperty("python", "");
                    if (python.isBlank() || !Path.of(python).isAbsolute()
                            || !Files.isRegularFile(Path.of(python)))
                        throw new IOException("Configure the selected managed Python first.");
                    Path staged = Files.createTempDirectory("zew-twister-preview-");
                    Path script = staged.resolve("twister_evidence.py");
                    try {
                        var resource = Activator.getDefault().getBundle()
                                .getEntry("tools/rtos_analysis/twister_evidence.py");
                        if (resource == null) throw new IOException("Bundled Twister importer is missing.");
                        try (var input = resource.openStream()) {
                            Files.copy(input, script);
                        }
                        var command = TracePythonLaunch.command(python, script,
                                "--report", report, "--mapping", mapping, "--pretty");
                        var run = new ProcessRunner().run(command, staged, Duration.ofSeconds(45),
                                monitor::isCanceled, ignored -> {}, ProjectContext.environment(settings));
                        if (monitor.isCanceled()) throw new InterruptedException();
                        if (run.exitCode() != 0 || run.truncated())
                            throw new IOException("Native report or mapping was rejected, or preview exceeded the output limit.");
                        result.set(run.output());
                    } finally {
                        try { Files.deleteIfExists(script); }
                        finally { Files.deleteIfExists(staged); }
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
            MessageDialog.openError(shell, "Twister evidence", "Import failed. Check the selected Python, report and mapping.");
            return;
        }
        if (result.get() != null && !shell.isDisposed()) new Preview(shell, result.get()).open();
    }

    private static String select(Shell shell, String title) {
        FileDialog dialog = new FileDialog(shell, SWT.OPEN);
        dialog.setText(title);
        dialog.setFilterExtensions(new String[] {"*.json", "*"});
        return dialog.open();
    }

    private static final class Preview extends TitleAreaDialog {
        private final String report;
        Preview(Shell shell, String report) {
            super(shell);
            this.report = report;
            setShellStyle(getShellStyle() | SWT.RESIZE);
        }
        @Override protected Control createDialogArea(Composite parent) {
            setTitle("Twister requirement observations — read only");
            setMessage("Historical report; mapping is user-declared, not verified against this design. "
                    + "No hardware qualification or requirement approval is implied.");
            Composite area = (Composite) super.createDialogArea(parent);
            Text text = new Text(area, SWT.BORDER | SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL);
            GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
            data.widthHint = 820;
            data.heightHint = 520;
            text.setLayoutData(data);
            text.setText(report);
            return area;
        }
    }
}
