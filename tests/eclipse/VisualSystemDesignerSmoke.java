// SPDX-License-Identifier: Apache-2.0
package zew.smoke;

import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.ide.IDE;

/** Installed candidate SWT workflow, using a disposable synthetic project, never a physical target. */
public final class VisualSystemDesignerSmoke {
    private static final String ID = "io.github.niwantha33.zew.ui.visualSystemDesigner";
    private VisualSystemDesignerSmoke() { }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("Visual System Designer: " + message);
    }
    private static Object field(Object object, String name) throws Exception {
        var field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }
    private static VisualSystemModel model(IEditorPart editor) throws Exception {
        return (VisualSystemModel)field(editor, "model");
    }
    private static Button button(Composite parent, String text) {
        for (var child : parent.getChildren()) {
            if (child instanceof Button b && b.getText().equals(text)) return b;
            if (child instanceof Composite c) {
                Button found = button(c, text);
                if (found != null) return found;
            }
        }
        return null;
    }
    private static void click(Button button) {
        check(button != null && button.isEnabled(), "button available");
        button.notifyListeners(SWT.Selection, new Event());
    }
    private static org.eclipse.swt.widgets.Text editableText(Composite parent) {
        for (var child : parent.getChildren()) {
            if (child instanceof org.eclipse.swt.widgets.Text t && t.getEditable()) return t;
            if (child instanceof Composite c) {
                var found = editableText(c);
                if (found != null) return found;
            }
        }
        return null;
    }
    private static void namedAdd(Button add, String name) {
        var display = add.getDisplay();
        var parent = add.getShell();
        var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        var completed = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable accept = () -> {
            var shell = display.getActiveShell();
            try {
                check(shell != null && shell != parent, "naming dialog opened");
                var input = editableText(shell);
                check(input != null, "custom name input available");
                input.setText(name);
                click(shell.getDefaultButton());
                completed.set(true);
            } catch (Throwable ex) {
                failure.set(ex);
                if (shell != null && shell != parent && !shell.isDisposed()) shell.close();
            }
        };
        display.timerExec(100, accept);
        try { click(add); }
        finally { display.timerExec(-1, accept); }
        if (failure.get() != null) throw new AssertionError("Naming dialog failed", failure.get());
        check(completed.get(), "custom name confirmed");
    }
    private static void key(Canvas canvas, int code) {
        Event e = new Event();
        e.keyCode = code;
        canvas.notifyListeners(SWT.KeyDown, e);
    }
    private static void dialog(IEditorPart editor, String simpleName, Class<?> argument, Object value) throws Exception {
        Class<?> type = editor.getClass().getClassLoader().loadClass("io.github.niwantha33.zew.ui." + simpleName);
        var ctor = type.getDeclaredConstructor(org.eclipse.swt.widgets.Shell.class, argument);
        ctor.setAccessible(true);
        var d = (org.eclipse.jface.dialogs.TitleAreaDialog)ctor.newInstance(editor.getSite().getShell(), value);
        try {
            d.create();
            check(d.getShell() != null && !d.getShell().isDisposed(), simpleName + " created");
        } finally {
            d.close();
        }
    }
    private static boolean readOnlyPreview(Composite parent, String expected) {
        for (var child : parent.getChildren()) {
            if (child instanceof org.eclipse.swt.widgets.Text text
                    && !text.getEditable() && text.getText().equals(expected)) return true;
            if (child instanceof Composite composite && readOnlyPreview(composite, expected)) return true;
        }
        return false;
    }

    private static void ecosystemPreview(IEditorPart editor, String type, Class<?> argument,
            Object value, String expected) throws Exception {
        var cls = editor.getClass().getClassLoader().loadClass(
                "io.github.niwantha33.zew.ui." + type + "$Preview");
        var ctor = cls.getDeclaredConstructor(org.eclipse.swt.widgets.Shell.class, argument);
        ctor.setAccessible(true);
        var preview = (org.eclipse.jface.dialogs.TitleAreaDialog)
                ctor.newInstance(editor.getSite().getShell(), value);
        try {
            preview.create();
            check(readOnlyPreview(preview.getShell(), expected), type + " read-only evidence content");
        } finally {
            preview.close();
        }
    }

    private static void ecosystemChecks(IEditorPart editor, org.eclipse.ui.IWorkbenchPage page)
            throws Exception {
        var bundle = org.eclipse.core.runtime.Platform.getBundle("io.github.niwantha33.zew.ui");
        for (String resource : new String[] {
                "tools/rtos_analysis/twister_evidence.py",
                "tools/rtos_analysis/perfetto_handoff.py",
                "tools/rtos_analysis/semantic_trace.py",
                "tools/rtos_analysis/zephyr_ctf_binary.py",
                "tools/rtos_analysis/causal_drift.py",
                "scripts/security_preview.py",
                "scripts/zew_evidence/native_security.py",
                "scripts/zew_evidence/spdx.py",
                "scripts/zew_evidence/collector.py"}) {
            var entry = bundle.getEntry(resource);
            check(entry != null, "installed resource " + resource);
            try (var input = entry.openStream()) {
                check(input.read() != -1, "nonempty installed resource " + resource);
            }
        }
        var registry = org.eclipse.core.runtime.Platform.getExtensionRegistry();
        for (String name : new String[] {"nativeReports", "nativeSecurityEvidence", "mcpConfiguration"}) {
            String id = "io.github.niwantha33.zew." + name;
            check(java.util.Arrays.stream(registry.getConfigurationElementsFor("org.eclipse.ui.commands"))
                    .anyMatch(e -> id.equals(e.getAttribute("id"))), "installed command " + id);
            check(java.util.Arrays.stream(registry.getConfigurationElementsFor("org.eclipse.ui.handlers"))
                    .anyMatch(e -> id.equals(e.getAttribute("commandId"))), "installed handler " + id);
        }
        var view = page.showView("io.github.niwantha33.zew.ui.taskDrift");
        try {
            var status = (Label)field(view, "status");
            check(button(status.getParent(), "Perfetto evidence...") != null, "Perfetto action");
            check(field(view, "selectedTrace") == null && field(view, "loadJob") == null,
                    "opening Task Drift starts no analysis");
        } finally {
            page.hideView(view);
        }
        String payload = "{\"status\":\"synthetic-test-only\"}";
        var resultType = io.github.niwantha33.zew.core.ProcessRunner.Result.class;
        ecosystemPreview(editor, "TwisterEvidencePreview", String.class, payload, payload);
        ecosystemPreview(editor, "PerfettoEvidencePreview", resultType,
                new io.github.niwantha33.zew.core.ProcessRunner.Result(3, payload, false), payload);
        ecosystemPreview(editor, "NativeSecurityEvidenceHandler", resultType,
                new io.github.niwantha33.zew.core.ProcessRunner.Result(1, payload, false), payload);
        ecosystemPreview(editor, "McpConfigurationHandler", String.class, payload, payload);
        System.out.println("PASS: installed ecosystem entry points, resources and passive previews");
    }

    public static void run() throws Exception {
        var monitor = new NullProgressMonitor();
        var project = ResourcesPlugin.getWorkspace().getRoot().getProject("vsd-smoke-" + UUID.randomUUID());
        var page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
        IEditorPart editor = null;
        try {
            project.create(monitor); project.open(monitor);
            var model = new VisualSystemModel();
            var thread = model.add(Kind.THREAD, "Sensor", 40, 40);
            var queue = model.add(Kind.QUEUE, "Samples", 240, 40);
            model.configureThread(thread.id(), new ThreadSettings(1, Activation.PERIODIC, 10000, 10000, 1000, 1024));
            model.configureResource(queue.id(), new QueueSettings(4, 8, 4));
            model.connect(new Link(thread.id(), queue.id(), Operation.QUEUE_PUT, 0));
            model.behavior().addState(thread.id(), "Idle");
            model.behavior().addMessage(thread.id(), queue.id(), "Publish");
            String original = model.serialize();
            var file = project.getFile("system.zewsystem");
            file.create(new ByteArrayInputStream(original.getBytes(StandardCharsets.UTF_8)), true, monitor);
            editor = IDE.openEditor(page, file, ID);
            check(editor.getClass().getName().endsWith(".VisualSystemDesignerEditor"), "native editor registered");
            check(!editor.isDirty() && model(editor).serialize().equals(original), "initial persisted model");
            var canvas = (Canvas)field(editor, "canvas");
            check(canvas != null && !canvas.isDisposed(), "native canvas");
            var palette = (org.eclipse.swt.widgets.List)field(editor, "palette");
            check(palette.getItemCount() == Kind.values().length, "all block kinds available");
            Composite library = palette.getParent();
            for (String label : new String[]{"Scheduling analysis…", "Resource risks…", "Behavior diagrams…",
                    "Import C architecture…", "Attach runtime overlay…", "Engineering report…",
                    "Scheduling timeline…", "Extended timing analysis…", "Native Zephyr reports…",
                    "Import Twister evidence…"})
                check(button(library, label) != null, "missing action " + label);

            palette.select(Kind.COMPONENT.ordinal());
            namedAdd(button(library, "Add block"), "CustomComponent");
            check(editor.isDirty() && model(editor).nodes().size() == 3, "palette add updates model and dirty state");
            UUID added = (UUID)field(editor, "selected");
            check(model(editor).node(added).name().equals("CustomComponent"), "developer-defined name retained");
            int x = model(editor).node(added).x();
            key(canvas, SWT.ARROW_RIGHT);
            check(model(editor).node(added).x() == x + 5, "keyboard move");
            click((Button)field(editor, "undoButton"));
            check(model(editor).node(added).x() == x, "undo move");
            click((Button)field(editor, "redoButton"));
            check(model(editor).node(added).x() == x + 5, "redo move");
            var root = canvas.getParent().getParent().getParent();
            for (String action : new String[]{"Find task…", "Select code folder…", "Regenerate C…",
                    "Open thread code…", "Analyze observed cycles…"})
                check(button(root, action) != null, "missing VSD-15 action " + action);
            String beforeNavigation = model(editor).serialize();
            click(button(root, "+"));
            check((Double)field(editor, "zoom") > 1.0, "zoom increases");
            check(model(editor).serialize().equals(beforeNavigation), "zoom leaves logical model unchanged");
            click(button(root, "100%"));
            check((Double)field(editor, "zoom") == 1.0, "zoom reset");
            check(canvas.getMenu() != null, "canvas context menu installed");
            check(!((Canvas)field(editor, "minimap")).isDisposed(), "overview installed");
            click(button(root, "Auto layout"));
            check(!model(editor).serialize().equals(beforeNavigation), "layout changes positions");
            click((Button)field(editor, "undoButton"));
            check(model(editor).serialize().equals(beforeNavigation), "auto layout is one undo operation");
            click((Button)field(editor, "redoButton"));
            String edited = model(editor).serialize();
            editor.doSave(monitor);
            check(!editor.isDirty(), "save clears dirty");
            try (var in = file.getContents()) {
                check(new String(in.readAllBytes(), StandardCharsets.UTF_8).equals(edited), "workspace bytes");
            }
            check(page.closeEditor(editor, false), "close saved editor");
            editor = null;
            editor = IDE.openEditor(page, file, ID);
            check(!editor.isDirty() && model(editor).serialize().equals(edited), "reopen exact saved state");
            var current = model(editor);
            var before = current.serialize();
            dialog(editor, "VisualBehaviorDialog", VisualSystemModel.class, current);
            dialog(editor, "VisualResourceAnalysisDialog", VisualSystemModel.class, current);
            var schedule = io.github.niwantha33.zew.core.VisualSchedulingAnalysis.analyze(current);
            dialog(editor, "VisualSchedulingDialog", schedule.getClass(), schedule);
            var timeline = io.github.niwantha33.zew.core.VisualSchedulingTimeline.simulate(current, 20000);
            dialog(editor, "VisualSchedulingTimelineDialog", timeline.getClass(), timeline);
            var report = io.github.niwantha33.zew.core.VisualEngineeringReport.create(current, null);
            dialog(editor, "VisualEngineeringReportDialog", report.getClass(), report);
            ecosystemChecks(editor, page);
            check(model(editor).serialize().equals(before) && !editor.isDirty(), "read-only dialog creation and close");
            check(((Label)field(editor, "overlayStatus")).getText().contains("detached"), "no unsolicited runtime evidence");
            check(!((Button)field(editor, "mapRuntime")).isEnabled(), "mapping disabled without evidence");
            System.out.println("VisualSystemDesignerSmoke PASS: native editor, controls, undo/redo, save/reopen and report dialogs (synthetic fixture)");
        } finally {
            if (editor != null) page.closeEditor(editor, false);
            if (project.exists()) project.delete(true, true, monitor);
        }
    }
}
