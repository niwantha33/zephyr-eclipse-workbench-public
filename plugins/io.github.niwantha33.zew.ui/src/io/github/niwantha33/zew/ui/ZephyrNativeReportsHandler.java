// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.console.ConsolePlugin;
import org.eclipse.ui.console.IConsole;
import org.eclipse.ui.console.MessageConsole;
import org.eclipse.ui.handlers.HandlerUtil;

import io.github.niwantha33.zew.core.BuildSession;
import io.github.niwantha33.zew.core.NativeReportRunner;
import io.github.niwantha33.zew.core.NativeReportRunner.Target;

/** Native reports for the selected project profile; never automatically rebuild/flash. */
public final class ZephyrNativeReportsHandler extends AbstractHandler {
    @Override public Object execute(ExecutionEvent event) {
        open(SelectedProject.fromMenuOrActive(event), HandlerUtil.getActiveShell(event));
        return null;
    }

    static void open(IProject project, Shell shell) {
        if (project == null || !project.isAccessible() || project.getLocation() == null) {
            MessageDialog.openInformation(shell, "Native Zephyr reports", "Select an imported Zephyr project.");
            return;
        }
        try {
            Properties selected = ProjectContext.settings(project);
            Path build = ProjectContext.buildDirectory(project, selected).toAbsolutePath().normalize();
            Path ninja = Path.of(selected.getProperty("tools.ninja")).toAbsolutePath().normalize();
            var choice = new ElementListSelectionDialog(shell, new LabelProvider() {
                @Override public String getText(Object element) { return ((Target) element).nativeName(); }
            });
            choice.setTitle("Native Zephyr reports");
            choice.setMessage("Select a native Ninja target for " + project.getName()
                    + " / " + ProjectContext.profileIdentity(selected));
            choice.setElements(Target.values());
            if (choice.open() != Dialog.OK) return;
            Target target = (Target) choice.getFirstResult();
            if (target == null) return;
            if (!MessageDialog.openQuestion(shell, "Authorize native report",
                    "Project: " + project.getName() + "\nBoard: " + selected.getProperty("board")
                    + "\nProfile: " + ProjectContext.profileIdentity(selected)
                    + "\nBuild: " + build + "\nNinja: " + ninja + "\nTarget: " + target.nativeName()
                    + "\n\nNinja can execute workspace build recipes, regenerate files and rebuild dependencies."
                    + " Run only for a trusted workspace and environment. No flash is requested."
                    + "\n\nDo you trust this workspace and authorize this exact report operation?")) return;
            schedule(project, selected, build, ninja, target);
        } catch (Exception failure) {
            MessageDialog.openError(shell, "Native Zephyr reports", "Cannot select a configured build profile: "
                    + failure.getMessage());
        }
    }

    private static void schedule(IProject project, Properties selected, Path build, Path ninja, Target target) {
        Job job = new Job("Native Zephyr " + target.nativeName() + " — " + project.getName()) {
            @Override protected IStatus run(IProgressMonitor monitor) {
                var console = new MessageConsole("Native report — " + project.getName() + " — " + target.nativeName(), null);
                var manager = ConsolePlugin.getDefault().getConsoleManager();
                manager.addConsoles(new IConsole[] {console});
                manager.showConsoleView(console);
                try (var stream = console.newMessageStream();
                     var session = BuildSession.acquire(Path.of(selected.getProperty("zew.setupRoot")),
                             monitor::isCanceled, Duration.ofMinutes(2), stream::println)) {
                    var current = ProjectContext.settings(project);
                    if (!current.equals(selected) || !build.equals(ProjectContext.buildDirectory(project, current)
                            .toAbsolutePath().normalize()))
                        throw new IOException("Project or profile changed after authorization. Select the report again.");
                    QualifiedProfileEnvironment.verify(current, monitor, stream::println);
                    ProjectVersionHandler.verifyBeforeBuild(project, monitor, stream::println);
                    ProjectContext.verifyManagedBuildCache(current, build);
                    QualifiedProfileEnvironment.verifyBuildCache(build, current, true);
                    if (monitor.isCanceled()) return Status.CANCEL_STATUS;
                    if (!current.equals(ProjectContext.settings(project)))
                        throw new IOException("Project settings changed during preflight.");
                    // Never switch to a global environment or prepare/download dependencies here.
                    var report = new NativeReportRunner().run(build, ninja, target,
                            ProjectContext.buildEnvironment(current), true, monitor::isCanceled);
                    stream.println("Historical native report; not a security or hardware qualification verdict.");
                    stream.println("Project: " + project.getName() + " | Profile: "
                            + ProjectContext.profileIdentity(current));
                    stream.println("Target: " + target.nativeName() + " | State: " + report.state()
                            + " | Exit: " + report.exitCode() + " | Truncated: " + report.truncated());
                    new java.util.TreeMap<>(report.before()).forEach((key, hash) ->
                            stream.println("Before SHA-256 " + key + ": " + hash));
                    new java.util.TreeMap<>(report.after()).forEach((key, hash) ->
                            stream.println("After SHA-256 " + key + ": " + hash));
                    stream.println("--- Untrusted native output (stdout/stderr) ---");
                    stream.println(safeOutput(report.untrustedOutput()));
                    if (monitor.isCanceled()) return Status.CANCEL_STATUS;
                    return "native-success".equals(report.state()) ? Status.OK_STATUS
                            : new Status(IStatus.WARNING, Activator.ID,
                                    "Native report " + report.state() + "; inspect its console.");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return Status.CANCEL_STATUS;
                } catch (Exception failure) {
                    if (monitor.isCanceled()) return Status.CANCEL_STATUS;
                    return new Status(IStatus.ERROR, Activator.ID,
                            "Native report unavailable. Check selected profile and upstream target support.", failure);
                }
            }
        };
        job.setRule(project);
        job.setUser(true);
        job.schedule();
    }

    /** Strip control and format characters from untrusted report text before local display. */
    static String safeOutput(String text) {
        var result = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            if (cp == '\n' || cp == '\t' || (!Character.isISOControl(cp)
                    && Character.getType(cp) != Character.FORMAT))
                result.appendCodePoint(cp);
            else result.append('?');
        });
        return result.toString();
    }
}
