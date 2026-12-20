// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.AiIntegerModel;
import io.github.niwantha33.zew.core.AiZephyrProject;
import java.nio.file.Path;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.DirectoryDialog;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.part.ViewPart;

/** Native, offline AI workbench. Imports data, never executes arbitrary model code. */
public final class EmbeddedAiStudioView extends ViewPart {
    public static final String ID = Activator.ID + ".embeddedAiStudio";
    private AiIntegerModel model;
    private Composite body;
    private Label identity, metrics, status, result;
    private Canvas topology;
    private Text input;
    private Table scores;
    private Button run, export, generate;

    @Override public void createPartControl(Composite parent) {
        parent.setLayout(new GridLayout(1, false));
        ScrolledComposite scroll = new ScrolledComposite(parent, SWT.V_SCROLL | SWT.H_SCROLL);
        scroll.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        scroll.setExpandHorizontal(true);
        scroll.setExpandVertical(true);
        body = new Composite(scroll, SWT.NONE);
        body.setLayout(layout(1));
        scroll.setContent(body);

        Label title = label(body, "ZEPHYR  /  EMBEDDED AI STUDIO");
        title.setFont(JFaceResources.getHeaderFont());
        label(body, "Import a local integer model, evaluate test inputs and export a portable C inference header.");
        label(body, "Backend: original CPU integer reference • No downloads, training services or board operations");

        Composite actions = new Composite(body, SWT.NONE);
        actions.setLayoutData(fill());
        actions.setLayout(layout(2));
        button(actions, "Import model…", this::importModel);
        export = button(actions, "Export C header…", this::exportModel);
        export.setEnabled(false);
        generate = button(actions, "Generate Zephyr app…", this::generateProject);
        generate.setEnabled(false);
        button(actions, "Datasets & training…", () -> {
            try { getSite().getPage().showView(AiDatasetStudioView.ID); }
            catch (org.eclipse.ui.PartInitException error) {
                MessageDialog.openError(getSite().getShell(), "Dataset Studio", error.getMessage());
            }
        });

        Group modelGroup = group(body, "01  /  MODEL");
        identity = label(modelGroup, "No model selected.");
        metrics = label(modelGroup, "Parameters, dimensions and operation count appear after import.");
        topology = new Canvas(modelGroup, SWT.DOUBLE_BUFFERED);
        GridData graph = new GridData(SWT.FILL, SWT.CENTER, true, false);
        graph.heightHint = 120;
        topology.setLayoutData(graph);
        topology.addPaintListener(e -> draw(e.gc, topology.getClientArea().width,
                                               topology.getClientArea().height));

        Group inference = group(body, "02  /  HOST INFERENCE");
        label(inference, "Enter normalized integer features (0–127), separated by commas.");
        Composite entry = new Composite(inference, SWT.NONE);
        entry.setLayoutData(fill());
        entry.setLayout(layout(2));
        input = new Text(entry, SWT.BORDER | SWT.SINGLE);
        input.setTextLimit(256);
        input.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        input.setEnabled(false);
        run = button(entry, "Run inference", this::evaluate);
        run.setEnabled(false);
        input.addListener(SWT.DefaultSelection, e -> evaluate());
        input.addModifyListener(e -> clearResult());
        result = label(inference, "No result.");
        result.setFont(JFaceResources.getBannerFont());

        scores = new Table(inference, SWT.BORDER | SWT.FULL_SELECTION | SWT.V_SCROLL);
        scores.setHeaderVisible(true);
        scores.setLinesVisible(true);
        GridData table = new GridData(SWT.FILL, SWT.FILL, true, false);
        table.heightHint = 155;
        scores.setLayoutData(table);
        column("Class", 160);
        column("Integer score (not probability)", 235);
        column("Prediction", 100);

        Group deployment = group(body, "03  /  DEPLOYMENT");
        label(deployment, "Export a C99 header or generate a new standalone Zephyr application with known-answer tests.");
        label(deployment, "ONNX conversion and external runtime experiments use the separate reviewed local CLI; see AI07 documentation.");
        label(deployment, "Imported model rights remain unverified. External runtime integration and on-device results are not qualified.");
        status = label(body, "Ready for a .zewai model.");
        scroll.addListener(SWT.Resize, e -> resize(scroll));
        resize(scroll);
    }

    private void resize(ScrolledComposite scroll) {
        if (body == null || body.isDisposed()) return;
        int width = Math.max(460, scroll.getClientArea().width);
        scroll.setMinSize(body.computeSize(width, SWT.DEFAULT));
    }

    private static GridLayout layout(int columns) {
        GridLayout l = new GridLayout(columns, false);
        l.marginWidth = 12;
        l.marginHeight = 10;
        l.horizontalSpacing = 10;
        l.verticalSpacing = 8;
        return l;
    }

    private static GridData fill() {
        return new GridData(SWT.FILL, SWT.CENTER, true, false);
    }

    private static Label label(Composite parent, String text) {
        Label label = new Label(parent, SWT.WRAP);
        label.setText(text);
        label.setLayoutData(fill());
        return label;
    }

    private static Group group(Composite parent, String title) {
        Group group = new Group(parent, SWT.NONE);
        group.setText(title);
        group.setLayout(layout(1));
        group.setLayoutData(fill());
        return group;
    }

    private static Button button(Composite parent, String text, Runnable action) {
        Button button = new Button(parent, SWT.PUSH);
        button.setText(text);
        button.addListener(SWT.Selection, e -> action.run());
        return button;
    }

    private void column(String title, int width) {
        TableColumn column = new TableColumn(scores, SWT.LEFT);
        column.setText(title);
        column.setWidth(width);
    }

    private void clearResult() {
        if (scores != null && !scores.isDisposed()) scores.removeAll();
        if (result != null && !result.isDisposed()) result.setText("No result for current input.");
    }

    private void importModel() {
        FileDialog dialog = new FileDialog(getSite().getShell(), SWT.OPEN);
        dialog.setText("Import local ZEW-AI-1 model");
        dialog.setFilterExtensions(new String[] {"*.zewai"});
        String selected = dialog.open();
        if (selected == null) return;
        // A failed replacement must never leave the old model exportable.
        model = null;
        run.setEnabled(false);
        export.setEnabled(false);
        generate.setEnabled(false);
        input.setEnabled(false);
        input.setText("");
        clearResult();
        identity.setText("No model selected.");
        metrics.setText("Parameters unavailable.");
        try {
            model = AiIntegerModel.load(Path.of(selected));
            identity.setText("SHA-256: " + model.sha256());
            metrics.setText(model.inputs() + " inputs  →  " + model.hidden() + " ReLU units  →  "
                    + model.outputs() + " outputs  |  " + model.parameterBytes()
                    + " parameter bytes  |  " + model.macTerms() + " MAC terms");
            input.setText(IntStream.range(0, model.inputs()).mapToObj(i -> "0")
                    .collect(Collectors.joining(",")));
            input.setEnabled(true);
            run.setEnabled(true);
            export.setEnabled(true);
            generate.setEnabled(true);
            status.setText("Model validated for reference CPU preview. Rights and target execution not verified.");
        } catch (Exception error) {
            model = null;
            status.setText("Import refused: invalid or unreadable ZEW-AI-1 model.");
            MessageDialog.openError(getSite().getShell(), "Model import refused",
                    "Select a bounded ZEW-AI-1 model. " + error.getMessage());
        }
        topology.redraw();
        body.layout(true, true);
    }

    private void evaluate() {
        if (model == null) return;
        clearResult();
        try {
            var prediction = model.infer(input.getText());
            int[] values = prediction.scores();
            String[] labels = model.labels();
            for (int i = 0; i < values.length; i++) {
                TableItem row = new TableItem(scores, SWT.NONE);
                row.setText(new String[] {labels[i], Integer.toString(values[i]),
                        i == prediction.index() ? "Selected" : ""});
            }
            result.setText("Prediction: " + prediction.label());
            status.setText("Reference host evaluation only; no MCU latency or accuracy measured.");
        } catch (IllegalArgumentException error) {
            status.setText("Input refused: " + error.getMessage());
        }
        body.layout(true, true);
    }

    private void exportModel() {
        if (model == null) return;
        FileDialog dialog = new FileDialog(getSite().getShell(), SWT.SAVE);
        dialog.setText("Export new C inference header");
        dialog.setFileName("zew_ai_model.h");
        dialog.setFilterExtensions(new String[] {"*.h"});
        dialog.setOverwrite(false);
        String selected = dialog.open();
        if (selected == null) return;
        try {
            Path destination = Path.of(selected);
            if (!destination.getFileName().toString().endsWith(".h"))
                throw new IllegalArgumentException("Choose a new .h file.");
            model.exportHeader(destination);
            status.setText("Header exported. Existing files were not overwritten. Build the target separately.");
        } catch (Exception error) {
            MessageDialog.openError(getSite().getShell(), "Export refused", error.getMessage());
            status.setText("Export failed; no successful deployment.");
        }
        body.layout(true, true);
    }

    private void generateProject() {
        if (model == null) return;
        try {
            model.infer(input.getText());
            DirectoryDialog folder = new DirectoryDialog(getSite().getShell());
            folder.setText("Choose parent directory for a new Zephyr application");
            String selected = folder.open();
            if (selected == null) return;
            InputDialog name = new InputDialog(getSite().getShell(), "New application folder",
                    "Choose a new folder name (letters, digits, underscore or hyphen).",
                    "zew-ai-app", value -> value.matches("[A-Za-z][A-Za-z0-9_-]{0,63}")
                            ? null : "Use a simple folder name.");
            if (name.open() != Window.OK) return;
            Path destination = Path.of(selected).toAbsolutePath().resolve(name.getValue());
            AiZephyrProject.generate(model, destination, input.getText());
            status.setText("Application generated: " + destination
                    + " — import as an Existing Zephyr Application, then select board and build.");
        } catch (Exception error) {
            MessageDialog.openError(getSite().getShell(), "Project generation refused", error.getMessage());
            status.setText("Generation failed; inspect any incomplete new directory.");
        }
        body.layout(true, true);
    }

    private void draw(GC gc, int width, int height) {
        if (width < 80 || height < 60) return;
        gc.setAntialias(SWT.ON);
        if (model == null) {
            gc.drawText("Import a model to inspect its layers.", 10, 18, true);
            return;
        }
        int gap = 22, margin = 8, w = Math.max(30, (width - 2 * margin - 2 * gap) / 3);
        int y = Math.max(4, (height - 68) / 2);
        String[] names = {"INPUT", "DENSE + ReLU", "OUTPUT"};
        int[] counts = {model.inputs(), model.hidden(), model.outputs()};
        for (int i = 0; i < 3; i++) {
            int x = margin + i * (w + gap);
            gc.drawRoundRectangle(x, y, w, 68, 12, 12);
            gc.drawText(names[i], x + 8, y + 8, true);
            gc.drawText(Integer.toString(counts[i]) + " units", x + 8, y + 32, true);
            if (i < 2) {
                int end = x + w + gap - 3;
                gc.drawLine(x + w, y + 34, end, y + 34);
                gc.drawLine(end, y + 34, end - 5, y + 29);
                gc.drawLine(end, y + 34, end - 5, y + 39);
            }
        }
    }

    @Override public void setFocus() {
        if (input != null && !input.isDisposed() && input.isEnabled()) input.setFocus();
        else if (body != null && !body.isDisposed()) body.setFocus();
    }
}
