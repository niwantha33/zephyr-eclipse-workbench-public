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
import java.util.concurrent.atomic.AtomicReference;
import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.resources.IProject;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.ProgressMonitorDialog;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.handlers.HandlerUtil;

/** Local import only: no native generation, network, source edits or target access. */
public final class NativeSecurityEvidenceHandler extends AbstractHandler {
    private static final List<String> RESOURCES = List.of("security_preview.py",
            "zew_evidence/__init__.py", "zew_evidence/collector.py",
            "zew_evidence/spdx.py", "zew_evidence/native_security.py");

    @Override public Object execute(ExecutionEvent event) {
        open(SelectedProject.fromMenuOrActive(event), HandlerUtil.getActiveShell(event));
        return null;
    }

    static void open(IProject project, Shell shell) {
        if (project == null || !project.isAccessible() || project.getLocation() == null) {
            MessageDialog.openInformation(shell, "Native security evidence", "Select an imported Zephyr project.");
            return;
        }
        final java.util.Properties settings;
        final Path initial;
        try {
            settings = ProjectContext.settings(project);
            initial = ProjectContext.buildDirectory(project, settings).toAbsolutePath().normalize();
        } catch (Exception failure) {
            MessageDialog.openError(shell, "Native security evidence", "Cannot resolve selected project profile.");
            return;
        }
        DirectoryDialog image = new DirectoryDialog(shell);
        image.setText("Select exact built image");
        image.setMessage("Choose the directory containing zephyr/.config and optional spdx documents. For sysbuild select one image explicitly.");
        image.setFilterPath(initial.toString());
        String build = image.open();
        if (build == null) return;
        FileDialog file = new FileDialog(shell, SWT.OPEN);
        file.setText("Select existing native hardenconfig JSON");
        file.setFilterExtensions(new String[] {"*.json", "*"});
        String report = file.open();
        if (report == null) return;
        InputDialog hash = new InputDialog(shell, "Capture configuration identity",
                "Enter the generated .config SHA-256 recorded during the hardenconfig capture, not a new hash.",
                "", value -> value.matches("[0-9a-f]{64}") ? null : "Enter 64 lowercase hexadecimal digits.");
        if (hash.open() != Window.OK) return;
        String expected = hash.getValue();
        if (!MessageDialog.openConfirm(shell, "Import local observations",
                "Project: " + project.getName() + "\nProfile: " + ProjectContext.profileIdentity(settings)
                + "\nExplicit image: " + build + "\n\n"
                + "This reads existing hardening and SPDX files. It does not verify that the selected image "
                + "belongs to this profile or bind evidence to firmware. No native command will be run."))
            return;
        var result = new AtomicReference<ProcessRunner.Result>();
        try {
            new ProgressMonitorDialog(shell).run(true, true, monitor -> {
                monitor.beginTask("Inspect native security evidence", -1);
                try {
                    if (!settings.equals(ProjectContext.settings(project)))
                        throw new IOException("Selected project settings changed.");
                    String python = settings.getProperty("python", "");
                    if (python.isBlank() || !Path.of(python).isAbsolute()
                            || !Files.isRegularFile(Path.of(python)))
                        throw new IOException("Configure the selected managed Python first.");
                    Path staged = Files.createTempDirectory("zew-native-security-");
                    try {
                        for (String resource : RESOURCES) {
                            if (monitor.isCanceled()) throw new InterruptedException();
                            var entry = Activator.getDefault().getBundle().getEntry("scripts/" + resource);
                            if (entry == null) throw new IOException("Missing installed evidence helper.");
                            Path destination = staged.resolve(resource);
                            Files.createDirectories(destination.getParent());
                            try (var input = entry.openStream()) {
                                Files.copy(input, destination);
                            }
                        }
                        var command = TracePythonLaunch.command(python, staged.resolve("security_preview.py"),
                                "--build", build, "--hardening-report", report,
                                "--expected-config-sha256", expected);
                        var run = new ProcessRunner().run(command, staged, Duration.ofSeconds(45),
                                monitor::isCanceled, ignored -> {}, ProjectContext.environment(settings));
                        if (monitor.isCanceled()) throw new InterruptedException();
                        if (run.truncated() || (run.exitCode() != 0 && run.exitCode() != 1))
                            throw new IOException("Evidence rejected or preview incomplete.");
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
            MessageDialog.openError(shell, "Native security evidence",
                    "Import failed. Check selected Python, exact image, JSON report and recorded configuration hash.");
            return;
        }
        if (result.get() != null && !shell.isDisposed()) new Preview(shell, result.get()).open();
    }

    private static final class Preview extends TitleAreaDialog {
        private final ProcessRunner.Result report;
        Preview(Shell shell, ProcessRunner.Result report) {
            super(shell);
            this.report = report;
            setShellStyle(getShellStyle() | SWT.RESIZE);
        }
        @Override protected Control createDialogArea(Composite parent) {
            setTitle("Native hardening and SPDX observations");
            setMessage((report.exitCode() == 1 ? "Configuration values differ. " : "Historical observations only. ")
                    + "Human review required. No security, compliance or firmware qualification verdict.");
            Composite area = (Composite) super.createDialogArea(parent);
            Text text = new Text(area, SWT.BORDER | SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL);
            GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
            data.widthHint = 820;
            data.heightHint = 520;
            text.setLayoutData(data);
            text.setText(ZephyrNativeReportsHandler.safeOutput(report.output()));
            return area;
        }
    }
}
