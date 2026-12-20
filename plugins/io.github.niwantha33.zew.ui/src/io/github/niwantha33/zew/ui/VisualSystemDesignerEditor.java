// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualCanvasGeometry;
import io.github.niwantha33.zew.core.VisualCanvasGeometry.Box;
import io.github.niwantha33.zew.core.VisualCanvasGeometry.Edge;
import io.github.niwantha33.zew.core.VisualCanvasGeometry.Route;
import org.eclipse.swt.graphics.Transform;
import io.github.niwantha33.zew.core.VisualSystemGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import io.github.niwantha33.zew.core.VisualSystemModel.Kind;
import io.github.niwantha33.zew.core.VisualSystemModel.Node;
import io.github.niwantha33.zew.core.VisualSystemModel.Link;
import io.github.niwantha33.zew.core.VisualSystemModel.Operation;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.dnd.*;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.*;
import org.eclipse.ui.part.EditorPart;

/** Native, project-local graphical architecture editor. No firmware is modified. */
public final class VisualSystemDesignerEditor extends EditorPart {
    public static final String ID = "io.github.niwantha33.zew.ui.visualSystemDesigner";
    private static final int WIDTH = VisualCanvasGeometry.WIDTH, HEIGHT = VisualCanvasGeometry.HEIGHT;
    private static final String TRANSFER_PREFIX = "zew.visualSystem:";
    private VisualSystemModel model;
    private IFile file;
    private Path sourceExport;
    private Button openThreadSource, inspectRuntimeTiming;
    private ZephyrCpuLoadView overlayView;
    private ZephyrCpuLoadView.OverlaySnapshot overlaySnapshot;
    private Path overlayTrace, overlayBuild;
    private ZephyrCpuLoadView.TraceStamp overlayStamp;
    private final java.util.Map<UUID, String> runtimeMapping = new java.util.LinkedHashMap<>();
    private java.util.Map<UUID, io.github.niwantha33.zew.core.VisualRuntimeOverlay.Row> runtimeRows = java.util.Map.of();
    private java.util.List<io.github.niwantha33.zew.core.VisualRuntimeOverlay.Row> observedRows = java.util.List.of();
    private final java.util.function.Consumer<ZephyrCpuLoadView.OverlaySnapshot> overlayListener = this::receiveOverlay;
    private Button mapRuntime, detachRuntime;
    private Label overlayStatus;
    private String baseline;
    private long stamp;
    private UUID selected, linkSource;
    private boolean unlink, dragging;
    private int dx, dy, dragX, dragY, pressX, pressY;
    private Canvas canvas;
    private ScrolledComposite scroll;
    private org.eclipse.swt.widgets.List palette;
    private Text details;
    private Label status, zoomLabel;
    private Canvas minimap;
    private double zoom = 1.0;
    private boolean grid = true, snap, panning;
    private Point panAnchor, panOrigin;
    private int sceneWidth = 650, sceneHeight = 460;
    private java.util.List<Box> routedBoxes = java.util.List.of();
    private java.util.List<Edge> routedEdges = java.util.List.of();
    private java.util.Map<Edge, Route> routes = java.util.Map.of();
    private Button rename, delete, connect, disconnect, configureThread, clearThread;
    private Button configureResource, clearResource;
    private final java.util.List<String> undo = new ArrayList<>(), redo = new ArrayList<>();
    private Button undoButton, redoButton;

    @Override public void init(IEditorSite site, IEditorInput input) throws PartInitException {
        if (!(input instanceof IFileEditorInput fi))
            throw new PartInitException("Open a workspace .zewsystem file.");
        file = fi.getFile();
        try (var stream = file.getContents()) {
            byte[] bytes = stream.readNBytes(VisualSystemModel.MAX_TEXT * 4 + 1);
            if (bytes.length > VisualSystemModel.MAX_TEXT * 4)
                throw new IllegalArgumentException("Design file is too large.");
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            model = VisualSystemModel.parse(text);
            baseline = model.serialize();
            stamp = file.getModificationStamp();
        } catch (CoreException | IOException | IllegalArgumentException ex) {
            throw new PartInitException("Cannot open system design: " + ex.getMessage(), ex);
        }
        setSite(site);
        setInput(input);
        setPartName(file.getName());
    }

    @Override public void createPartControl(Composite parent) {
        parent.setLayout(new GridLayout(1, false));
        Label title = new Label(parent, SWT.NONE);
        title.setText("ZEPHYR  /  VISUAL SYSTEM DESIGNER");
        Label subtitle = new Label(parent, SWT.WRAP);
        subtitle.setText("Design only • Place blocks, connect relationships and configure thread and RTOS resource assumptions.");
        subtitle.setLayoutData(fill());
        Composite tools = new Composite(parent, SWT.NONE);
        tools.setLayoutData(fill());
        tools.setLayout(new org.eclipse.swt.layout.RowLayout(SWT.HORIZONTAL));
        rename = button(tools, "Rename", this::renameSelected);
        delete = button(tools, "Delete", this::deleteSelected);
        connect = button(tools, "Connect", () -> beginLink(false));
        disconnect = button(tools, "Disconnect", () -> beginLink(true));
        undoButton = button(tools, "Undo", () -> restore(undo, redo));
        redoButton = button(tools, "Redo", () -> restore(redo, undo));
        button(tools, "Cancel link", this::cancelLink);
        button(tools, "Generate C…", this::generateCode);
        button(tools, "Regenerate C…", this::regenerateCode);
        button(tools, "Find task…", this::findTask);
        button(tools, "Select code folder…", this::chooseSourceExport);

        Composite navigation = new Composite(parent, SWT.NONE);
        navigation.setLayoutData(fill());
        navigation.setLayout(new org.eclipse.swt.layout.RowLayout(SWT.HORIZONTAL));
        button(navigation, "−", () -> setZoom(zoom / 1.25));
        zoomLabel = new Label(navigation, SWT.NONE);
        zoomLabel.setText("100%");
        button(navigation, "+", () -> setZoom(zoom * 1.25));
        button(navigation, "100%", () -> setZoom(1.0));
        button(navigation, "Fit", this::fitCanvas);
        Button showGrid = new Button(navigation, SWT.CHECK);
        showGrid.setText("Grid"); showGrid.setSelection(grid);
        showGrid.addListener(SWT.Selection, e -> { grid = showGrid.getSelection(); canvas.redraw(); });
        Button snapGrid = new Button(navigation, SWT.CHECK);
        snapGrid.setText("Snap"); snapGrid.setSelection(snap);
        snapGrid.addListener(SWT.Selection, e -> snap = snapGrid.getSelection());
        button(navigation, "Auto layout", this::autoLayout);
        Label navigationHelp = new Label(navigation, SWT.NONE);
        navigationHelp.setText("Ctrl+wheel: zoom   Middle drag: pan");

        SashForm split = new SashForm(parent, SWT.HORIZONTAL | SWT.SMOOTH);
        split.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        ScrolledComposite libraryScroll = new ScrolledComposite(split, SWT.V_SCROLL | SWT.H_SCROLL);
        libraryScroll.setExpandHorizontal(true);
        libraryScroll.setExpandVertical(true);
        Group left = new Group(libraryScroll, SWT.NONE);
        libraryScroll.setContent(left);
        left.setText("BLOCK LIBRARY");
        left.setLayout(new GridLayout(1, false));
        palette = new org.eclipse.swt.widgets.List(left, SWT.BORDER | SWT.SINGLE | SWT.V_SCROLL);
        palette.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        ((GridData)palette.getLayoutData()).heightHint = 115;
        for (Kind k : Kind.values()) palette.add(k.name());
        palette.select(0);
        button(left, "Add block", this::addFromPalette).setLayoutData(fill());
        palette.addListener(SWT.DefaultSelection, e -> addFromPalette());
        button(left, "Scheduling analysis…", () -> new VisualSchedulingDialog(getSite().getShell(),
                io.github.niwantha33.zew.core.VisualSchedulingAnalysis.analyze(model)).open()).setLayoutData(fill());
        button(left, "Scheduling timeline…", this::showSchedulingTimeline).setLayoutData(fill());
        button(left, "Extended timing analysis…", this::extendedTimingAnalysis).setLayoutData(fill());
        button(left, "Resource risks…", () -> new VisualResourceAnalysisDialog(getSite().getShell(), model)
                .open()).setLayoutData(fill());
        button(left, "Behavior diagrams…", this::editBehavior).setLayoutData(fill());
        button(left, "Import C architecture…", this::importArchitecture).setLayoutData(fill());
        button(left, "Import Twister evidence…", () ->
                TwisterEvidencePreview.open(getSite().getShell(), file.getProject())).setLayoutData(fill());
        button(left, "Attach runtime overlay…", this::attachRuntime).setLayoutData(fill());
        mapRuntime = button(left, "Map selected thread…", this::mapRuntimeThread);
        mapRuntime.setLayoutData(fill());
        detachRuntime = button(left, "Detach overlay", this::detachOverlay);
        detachRuntime.setLayoutData(fill());
        button(left, "Native Zephyr reports…", () -> ZephyrNativeReportsHandler.open(file.getProject(), getSite().getShell())).setLayoutData(fill());
        button(left, "Engineering report…", this::exportEngineeringReport).setLayoutData(fill());

        libraryScroll.setMinSize(left.computeSize(SWT.DEFAULT, SWT.DEFAULT));
        scroll = new ScrolledComposite(split, SWT.BORDER | SWT.H_SCROLL | SWT.V_SCROLL);
        canvas = new Canvas(scroll, SWT.NONE);
        canvas.setBackground(parent.getDisplay().getSystemColor(SWT.COLOR_LIST_BACKGROUND));
        canvas.setForeground(parent.getDisplay().getSystemColor(SWT.COLOR_LIST_FOREGROUND));
        scroll.setContent(canvas);
        scroll.setExpandHorizontal(true);
        scroll.setExpandVertical(true);
        canvas.addPaintListener(e -> paint(e.gc));
        canvas.addListener(SWT.MouseDown, e -> {
            if (e.button == 2) {
                panning = true; panAnchor = canvas.toDisplay(e.x, e.y); panOrigin = scroll.getOrigin();
                canvas.setCapture(true); return;
            }
            mouseDown(e.button, logical(e.x), logical(e.y));
        });
        canvas.addListener(SWT.MouseMove, e -> {
            if (panning) {
                Point now = canvas.toDisplay(e.x, e.y);
                scroll.setOrigin(Math.max(0, panOrigin.x + panAnchor.x - now.x),
                        Math.max(0, panOrigin.y + panAnchor.y - now.y));
                redrawMinimap();
            } else {
                Node hovered = hit(logical(e.x), logical(e.y));
                String tip = hovered == null || dragging ? null : hovered.name() + "\n" + configuration(hovered);
                if (tip != null && hovered.kind() == Kind.THREAD) {
                    var t = model.threadSettings(hovered.id());
                    if (t.isPresent()) tip += "\nDeadline: " + time(t.get().deadlineUs())
                            + "\nWCET: " + time(t.get().wcetUs())
                            + "\nStack: " + t.get().stackBytes() + " B"
                            + (t.get().warnings().isEmpty() ? "" : "\n" + String.join("\n", t.get().warnings()));
                }
                if (!java.util.Objects.equals(canvas.getToolTipText(), tip)) canvas.setToolTipText(tip);
                mouseMove(logical(e.x), logical(e.y));
            }
        });
        canvas.addListener(SWT.MouseUp, e -> {
            if (e.button == 2) { panning = false; canvas.setCapture(false); return; }
            mouseUp(e.button, logical(e.x), logical(e.y));
        });
        canvas.addListener(SWT.MouseDoubleClick, e -> {
            if (e.button != 1 || linkSource != null) return;
            dragging = false; canvas.setCapture(false);
            Node n = hit(logical(e.x), logical(e.y));
            selected = n == null ? null : n.id();
            refresh();
            editSelectedProperties();
        });
        canvas.addListener(SWT.MouseWheel, e -> {
            if ((e.stateMask & SWT.CTRL) != 0 && e.count != 0) {
                e.doit = false; setZoom(zoom * (e.count > 0 ? 1.25 : 0.8));
            }
        });
        installContextMenu();
        scroll.getHorizontalBar().addListener(SWT.Selection, e -> redrawMinimap());
        scroll.getVerticalBar().addListener(SWT.Selection, e -> redrawMinimap());
        scroll.addListener(SWT.Resize, e -> redrawMinimap());
        canvas.addListener(SWT.KeyDown, e -> {
            if (e.keyCode == SWT.ESC) { dragging = false; panning = false; canvas.setCapture(false); cancelLink(); return; }
            if (e.keyCode == SWT.CR) { editSelectedProperties(); return; }
            if (e.keyCode == SWT.DEL) deleteSelected();
            if (selected == null || dragging) return;
            int step = snap || (e.stateMask & SWT.SHIFT) != 0 ? 20 : 5;
            int x = e.keyCode == SWT.ARROW_LEFT ? -step : e.keyCode == SWT.ARROW_RIGHT ? step : 0;
            int y = e.keyCode == SWT.ARROW_UP ? -step : e.keyCode == SWT.ARROW_DOWN ? step : 0;
            if (x != 0 || y != 0) {
                Node n = model.node(selected);
                change(() -> model.move(n.id(), x == 0 ? n.x() : VisualCanvasGeometry.snap(n.x() + x, snap),
                        y == 0 ? n.y() : VisualCanvasGeometry.snap(n.y() + y, snap)));
                revealSelection();
            }
        });
        Group right = new Group(split, SWT.NONE);
        right.setText("BLOCK DETAILS");
        right.setLayout(new GridLayout(1, false));
        details = new Text(right, SWT.MULTI | SWT.WRAP | SWT.READ_ONLY | SWT.V_SCROLL | SWT.BORDER);
        details.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        configureThread = button(right, "Thread properties…", this::editThread);
        configureThread.setLayoutData(fill());
        openThreadSource = button(right, "Open thread code…", this::openSelectedThreadSource);
        openThreadSource.setLayoutData(fill());
        inspectRuntimeTiming = button(right, "Analyze observed cycles…", this::inspectRuntimeTiming);
        inspectRuntimeTiming.setLayoutData(fill());
        clearThread = button(right, "Clear thread settings", this::clearThread);
        clearThread.setLayoutData(fill());
        configureResource = button(right, "Resource properties…", this::editResource);
        configureResource.setLayoutData(fill());
        clearResource = button(right, "Clear resource settings", this::clearResource);
        clearResource.setLayoutData(fill());
        Label mapTitle = new Label(right, SWT.NONE);
        mapTitle.setText("OVERVIEW · click to navigate");
        minimap = new Canvas(right, SWT.BORDER | SWT.DOUBLE_BUFFERED);
        GridData mapData = new GridData(SWT.FILL, SWT.CENTER, true, false);
        mapData.heightHint = 105;
        minimap.setLayoutData(mapData);
        minimap.addPaintListener(e -> paintMinimap(e.gc));
        minimap.addListener(SWT.MouseDown, e -> {
            if (e.button != 1) return;
            double scale = mapScale();
            Rectangle area = scroll.getClientArea();
            scroll.setOrigin(Math.max(0, pixel((int)((e.x - 4) / scale)) - area.width / 2),
                    Math.max(0, pixel((int)((e.y - 4) / scale)) - area.height / 2));
            redrawMinimap();
        });
        split.setWeights(new int[] {20, 57, 23});
        overlayStatus = new Label(parent, SWT.WRAP);
        overlayStatus.setLayoutData(fill());
        overlayStatus.setText("Runtime overlay detached.");
        status = new Label(parent, SWT.WRAP);
        status.setLayoutData(fill());
        status.setText("Select a block, then Connect or Disconnect and select the target.");
        installDragDrop();
        refresh();
    }

    private static GridData fill() { return new GridData(SWT.FILL, SWT.CENTER, true, false); }
    private static Button button(Composite parent, String label, Runnable action) {
        Button b = new Button(parent, SWT.PUSH);
        b.setText(label);
        b.addListener(SWT.Selection, e -> action.run());
        return b;
    }
    private static int bound(int p) { return Math.max(0, Math.min(VisualSystemModel.MAX_COORDINATE, p)); }
    private void installDragDrop() {
        DragSource source = new DragSource(palette, DND.DROP_COPY);
        source.setTransfer(TextTransfer.getInstance());
        source.addDragListener(new DragSourceAdapter() {
            @Override public void dragStart(DragSourceEvent e) { e.doit = palette.getSelectionIndex() >= 0; }
            @Override public void dragSetData(DragSourceEvent e) {
                if (palette.getSelectionIndex() >= 0)
                    e.data = TRANSFER_PREFIX + palette.getSelection()[0];
            }
        });
        DropTarget target = new DropTarget(canvas, DND.DROP_COPY);
        target.setTransfer(TextTransfer.getInstance());
        target.addDropListener(new DropTargetAdapter() {
            @Override public void dragOver(DropTargetEvent e) {
                e.detail = DND.DROP_COPY;
                e.feedback = DND.FEEDBACK_SCROLL;
            }
            @Override public void drop(DropTargetEvent e) {
                if (!(e.data instanceof String s) || !s.startsWith(TRANSFER_PREFIX)) {
                    e.detail = DND.DROP_NONE; return;
                }
                try {
                    Kind k = Kind.valueOf(s.substring(TRANSFER_PREFIX.length()));
                    Point p = canvas.toControl(e.x, e.y);
                    add(k, VisualCanvasGeometry.snap(logical(p.x), snap), VisualCanvasGeometry.snap(logical(p.y), snap));
                } catch (IllegalArgumentException ex) { e.detail = DND.DROP_NONE; }
            }
        });
    }
    private void addFromPalette() {
        if (palette.getSelectionIndex() < 0) return;
        Point p = scroll.getOrigin();
        try {
            var position = VisualCanvasGeometry.place(boxes(), logical(p.x) + 20, logical(p.y) + 20);
            add(Kind.valueOf(palette.getSelection()[0]), position.x(), position.y());
            revealSelection();
        } catch (IllegalArgumentException ex) { status.setText(ex.getMessage()); }
    }
    private void add(Kind k, int x, int y) {
        InputDialog dialog = new InputDialog(getSite().getShell(), "Create " + k.name(),
                "Enter your block name:", "", value -> {
                    try { new Node(UUID.randomUUID(), k, value, x, y); return null; }
                    catch (IllegalArgumentException ex) { return ex.getMessage(); }
                });
        if (dialog.open() != Window.OK) return;
        change(() -> selected = model.add(k, dialog.getValue(), x, y).id());
        canvas.setFocus();
    }
    private Rectangle rect(Node n) {
        return dragging && n.id().equals(selected)
                ? new Rectangle(dragX, dragY, WIDTH, HEIGHT) : new Rectangle(n.x(), n.y(), WIDTH, HEIGHT);
    }
    private Node hit(int x, int y) {
        var nodes = model.nodes();
        for (int i = nodes.size() - 1; i >= 0; i--)
            if (rect(nodes.get(i)).contains(x, y)) return nodes.get(i);
        return null;
    }
    private void mouseDown(int button, int x, int y) {
        if (button != 1) return;
        canvas.setFocus();
        Node n = hit(x, y);
        if (linkSource != null) {
            if (n != null) {
                UUID from = linkSource, to = n.id();
                boolean remove = unlink;
                linkSource = null;
                cancelLink();
                if (remove) disconnectSelected(from, to); else connectSelected(from, to);
            } else cancelLink();
            return;
        }
        selected = n == null ? null : n.id();
        dragging = n != null;
        if (dragging) {
            pressX = x; pressY = y;
            dx = x - n.x(); dy = y - n.y();
            dragX = n.x(); dragY = n.y();
            canvas.setCapture(true);
        }
        refresh();
    }
    private void connectSelected(UUID source, UUID target) {
        if (source.equals(target)) {
            status.setText("Cannot link a block to itself.");
            return;
        }
        Kind from = model.node(source).kind(), to = model.node(target).kind();
        Operation[] choices = java.util.Arrays.stream(Operation.values())
                .filter(op -> op.supports(from, to)).toArray(Operation[]::new);
        Operation operation = choices[0];
        if (choices.length > 1) {
            var dialog = new ElementListSelectionDialog(getSite().getShell(), new LabelProvider());
            dialog.setTitle("Connection operation");
            dialog.setMessage("Choose a thread-to-resource operation, or GENERIC for architecture only.");
            dialog.setElements(choices);
            if (dialog.open() != Window.OK) { refresh(); return; }
            operation = (Operation) dialog.getFirstResult();
        }
        long mask = 0;
        if (operation.needsMask()) {
            Operation selectedOperation = operation;
            var dialog = new InputDialog(getSite().getShell(), "Event operation mask",
                    "Enter a nonzero 32-bit mask (decimal or 0x hex).", "", value -> {
                        try {
                            new Link(source, target, selectedOperation, VisualResourceSettingsDialog.mask(value));
                            return null;
                        } catch (IllegalArgumentException ex) { return ex.getMessage(); }
                    });
            if (dialog.open() != Window.OK) { refresh(); return; }
            mask = VisualResourceSettingsDialog.mask(dialog.getValue());
        }
        Link link = new Link(source, target, operation, mask);
        change(() -> model.connect(link));
    }
    private void disconnectSelected(UUID source, UUID target) {
        var links = model.links().stream()
                .filter(l -> l.source().equals(source) && l.target().equals(target)).toList();
        if (links.isEmpty()) { status.setText("Unknown connection."); return; }
        Link link = links.get(0);
        if (links.size() > 1) {
            var dialog = new ElementListSelectionDialog(getSite().getShell(), new LabelProvider() {
                @Override public String getText(Object element) { return operationLabel((Link) element); }
            });
            dialog.setTitle("Disconnect operation");
            dialog.setMessage("Choose the exact connection to remove.");
            dialog.setElements(links.toArray());
            if (dialog.open() != Window.OK) { refresh(); return; }
            link = (Link) dialog.getFirstResult();
        }
        Link chosen = link;
        change(() -> model.disconnect(chosen));
    }
    private static String operationLabel(Link link) {
        return link.operation().name() + (link.operation().needsMask()
                ? " 0x" + Long.toHexString(link.mask()) : "");
    }
    private void mouseMove(int x, int y) {
        if (!dragging || (x == pressX && y == pressY)) return;
        dragX = VisualCanvasGeometry.snap(x - dx, snap); dragY = VisualCanvasGeometry.snap(y - dy, snap);
        canvas.redraw();
    }
    private void mouseUp(int button, int x, int y) {
        if (button != 1 || !dragging) return;
        dragging = false;
        canvas.setCapture(false);
        if (x == pressX && y == pressY) { refresh(); return; }
        UUID id = selected;
        int nx = VisualCanvasGeometry.snap(x - dx, snap), ny = VisualCanvasGeometry.snap(y - dy, snap);
        change(() -> model.move(id, nx, ny));
    }
    private void beginLink(boolean remove) {
        if (selected == null) return;
        linkSource = selected; unlink = remove;
        status.setText((remove ? "Disconnect: " : "Connect: ") + model.node(selected).name() + " → select target");
        canvas.setFocus();
        canvas.redraw();
    }
    private void cancelLink() {
        linkSource = null;
        status.setText("Select a block, then Connect or Disconnect and select the target.");
        canvas.redraw();
        redrawMinimap();
    }
    private void exportEngineeringReport() {
        io.github.niwantha33.zew.core.VisualEngineeringReport.RuntimeEvidence runtime = null;
        if (overlaySnapshot != null && overlayStamp != null
                && overlayStamp.equals(ZephyrCpuLoadView.TraceStamp.read(overlayTrace))) {
            var observed = overlaySnapshot.result();
            runtime = new io.github.niwantha33.zew.core.VisualEngineeringReport.RuntimeEvidence(
                    observed.trace().toString(), observed.build().toString(), observed.startNs(), observed.endNs(),
                    overlayStamp.toString(), runtimeRows);
        }
        final io.github.niwantha33.zew.core.VisualEngineeringReport.Result report;
        try {
            report = io.github.niwantha33.zew.core.VisualEngineeringReport.create(model, runtime);
        } catch (IllegalArgumentException ex) {
            MessageDialog.openError(getSite().getShell(), "Engineering report unavailable", ex.getMessage());
            return;
        }
        var preview = new VisualEngineeringReportDialog(getSite().getShell(), report);
        if (preview.open() != Window.OK) return;
        DirectoryDialog chooser = new DirectoryDialog(getSite().getShell());
        chooser.setText("Select parent directory for a new zew-engineering-report folder");
        String selectedDirectory = chooser.open();
        if (selectedDirectory == null) return;
        Path output = Path.of(selectedDirectory).resolve("zew-engineering-report");
        boolean created = false;
        try {
            Files.createDirectory(output);
            created = true;
            Files.writeString(output.resolve("ENGINEERING_REPORT.md"), report.report(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            Files.writeString(output.resolve("design.zewsystem"), report.design(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            Files.writeString(output.resolve("SHA256SUMS.txt"), report.sha256() + "  design.zewsystem\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            MessageDialog.openInformation(getSite().getShell(), "Report exported",
                    output + "\nDesign review only. Qualification checklist remains open.");
        } catch (IOException | SecurityException ex) {
            MessageDialog.openError(getSite().getShell(), "Report export failed", ex.getMessage()
                    + (created ? "\nPartial export may remain; choose a new directory on retry."
                            : "\nExisting files are never overwritten."));
        }
    }
    private void generateCode() {
        final VisualSystemGenerator.Result generated;
        try {
            generated = VisualSystemGenerator.generate(model);
        } catch (IllegalArgumentException ex) {
            MessageDialog.openError(getSite().getShell(), "Cannot generate system", ex.getMessage());
            return;
        }
        StringBuilder preview = new StringBuilder("Export a standalone Zephyr scaffold from the current editor state, including unsaved edits. "
                + "No original application files are changed, and no threads start automatically.\n\n");
        preview.append(String.join("\n", generated.files().keySet()));
        preview.append("\ndesign.zewsystem (input snapshot)");
        if (!generated.warnings().isEmpty()) {
            preview.append("\n\nWarnings:\n");
            for (String warning : generated.warnings().stream().limit(8).toList())
                preview.append("• ").append(warning).append("\n");
            if (generated.warnings().size() > 8) preview.append("Additional warnings in GENERATION.txt.\n");
        }
        preview.append("\nTarget build and runtime verification are required. Continue?");
        if (!MessageDialog.openQuestion(getSite().getShell(), "Generate Zephyr scaffold", preview.toString())) return;
        DirectoryDialog chooser = new DirectoryDialog(getSite().getShell());
        chooser.setText("Select parent directory for a new zew-system-generated folder");
        String selectedDirectory = chooser.open();
        if (selectedDirectory == null) return;
        Path output = Path.of(selectedDirectory).resolve("zew-system-generated");
        boolean created = false;
        try {
            Files.createDirectory(output); // Never reuse or replace an existing directory.
            created = true;
            for (var entry : generated.files().entrySet()) {
                Files.writeString(output.resolve(entry.getKey()), entry.getValue(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
            Files.writeString(output.resolve("design.zewsystem"), model.serialize(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            sourceExport = output;
            status.setText("Generated standalone scaffold: " + output);
            MessageDialog.openInformation(getSite().getShell(), "Generation complete",
                    "Generated in " + output + "\nReview GENERATION.txt before building. No build or flash was run.");
        } catch (IOException | SecurityException ex) {
            MessageDialog.openError(getSite().getShell(), "Generation failed", ex.getMessage()
                    + (created ? "\nA partial export may remain in " + output + ". Inspect it or choose a different parent directory."
                            : "\nNo existing export is overwritten. Choose another parent directory."));
        }
    }
    private void regenerateCode() {
        if (sourceExport == null && !chooseSourceExport()) return;
        // Never replace files behind unsaved source editor buffers. The design itself
        // may remain dirty; its current snapshot is the explicit generation input.
        for (IEditorPart editor : getSite().getPage().getDirtyEditors()) {
            if (editor != this) {
                MessageDialog.openWarning(getSite().getShell(), "Save source edits first",
                        "Save or close other dirty editors before regenerating.");
                return;
            }
        }
        try {
            var plan = io.github.niwantha33.zew.core.VisualSystemRegenerator.plan(sourceExport, model);
            String preview = "Regenerate in " + plan.root()
                    + "\n\nReplace unchanged generated files:\n"
                    + String.join("\n", plan.replacements().keySet())
                    + "\n\nCreate new thread sources:\n" + String.join("\n", plan.additions().keySet())
                    + "\n\nRemoved thread sources retained on disk (excluded from generated CMake):\n"
                    + String.join("\n", plan.retainedRemovedSources())
                    + "\n\nExisting user sources and main.c are never replaced. "
                    + "Renamed aliases or removed objects may require manual code updates. "
                    + "Stop concurrent builds and external edits. A managed-file backup is retained; "
                    + "the full operation is not atomic. Continue?";
            if (!MessageDialog.openQuestion(getSite().getShell(), "Review regeneration", preview)) return;
            Path backup = io.github.niwantha33.zew.core.VisualSystemRegenerator.apply(plan, model);
            sourceExport = plan.root();
            try {
                for (var container : org.eclipse.core.resources.ResourcesPlugin.getWorkspace().getRoot()
                        .findContainersForLocationURI(sourceExport.toUri()))
                    container.refreshLocal(IResource.DEPTH_ONE, null);
            } catch (CoreException ex) {
                MessageDialog.openWarning(getSite().getShell(), "Refresh workspace",
                        "Regeneration completed, but workspace refresh failed. Refresh manually: " + ex.getMessage());
            }
            status.setText("Regenerated standalone scaffold: " + sourceExport);
            MessageDialog.openInformation(getSite().getShell(), "Regeneration complete",
                    "Managed-file backup: " + backup + "\nReview aliases and application integration before building.");
        } catch (IOException | IllegalArgumentException | SecurityException ex) {
            MessageDialog.openError(getSite().getShell(), "Regeneration unavailable", ex.getMessage());
        }
    }
    private static io.github.niwantha33.zew.core.VisualSchedulingAnalysis.Interference timingBounds(String text) {
        String[] parts = text.strip().split("\\s+");
        if (parts.length != 4) throw new IllegalArgumentException("Enter four nonnegative whole numbers.");
        try {
            return new io.github.niwantha33.zew.core.VisualSchedulingAnalysis.Interference(
                    Long.parseLong(parts[0]), Long.parseLong(parts[1]),
                    Long.parseLong(parts[2]), Long.parseLong(parts[3]));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Enter four nonnegative whole numbers within the supported range.");
        }
    }
    private void showSchedulingTimeline() {
        InputDialog dialog = new InputDialog(getSite().getShell(), "Scheduling timeline",
                "Simulation horizon in microseconds (1..1000000000; up to 10000 releases):",
                "100000", value -> {
                    try {
                        long horizon = Long.parseLong(value.strip());
                        return horizon > 0 && horizon <= io.github.niwantha33.zew.core.VisualSchedulingTimeline.MAX_HORIZON_US
                                ? null : "Horizon outside supported range.";
                    } catch (NumberFormatException ex) { return "Enter a whole number."; }
                });
        if (dialog.open() != Window.OK) return;
        try {
            var result = io.github.niwantha33.zew.core.VisualSchedulingTimeline.simulate(model,
                    Long.parseLong(dialog.getValue().strip()));
            new VisualSchedulingTimelineDialog(getSite().getShell(), result).open();
        } catch (IllegalArgumentException ex) {
            MessageDialog.openError(getSite().getShell(), "Timeline unavailable", ex.getMessage());
        }
    }
    private void extendedTimingAnalysis() {
        InputDialog dialog = new InputDialog(getSite().getShell(), "Extended timing assumptions",
                "Enter four values in microseconds, separated by spaces:\n"
                + "Common release jitter | common blocking | ISR WCET | ISR minimum interval\n"
                + "Use zero for excluded terms. Bounds apply to every task; one sporadic ISR stream.",
                "0 0 0 0", value -> {
                    try { timingBounds(value); return null; }
                    catch (IllegalArgumentException ex) { return ex.getMessage(); }
                });
        if (dialog.open() != Window.OK) return;
        var bounds = timingBounds(dialog.getValue());
        new VisualSchedulingDialog(getSite().getShell(),
                io.github.niwantha33.zew.core.VisualSchedulingAnalysis.analyze(model, bounds),
                bounds.active()).open();
    }
    private void findTask() {
        var dialog = new ElementListSelectionDialog(getSite().getShell(), new LabelProvider() {
            @Override public String getText(Object element) {
                Node n = (Node) element;
                return n.name() + " [" + n.id() + "]";
            }
        });
        dialog.setTitle("Find task");
        dialog.setMessage("Filter by task name or stable ID, then select to reveal.");
        dialog.setElements(model.nodes().stream().filter(n -> n.kind() == Kind.THREAD).toArray());
        if (dialog.open() != Window.OK) return;
        Node node = (Node) dialog.getFirstResult();
        if (node == null) return;
        cancelLink();
        selected = node.id();
        refresh();
        revealSelection();
        canvas.setFocus();
    }
    private boolean chooseSourceExport() {
        DirectoryDialog chooser = new DirectoryDialog(getSite().getShell());
        chooser.setText("Select generated code folder containing design.zewsystem");
        if (sourceExport != null) chooser.setFilterPath(sourceExport.toString());
        String folder = chooser.open();
        if (folder == null) return false;
        Path candidate = Path.of(folder);
        try {
            readExportDesign(candidate);
            sourceExport = candidate;
            status.setText("Thread code folder: " + sourceExport);
            return true;
        } catch (IOException | IllegalArgumentException | SecurityException ex) {
            MessageDialog.openError(getSite().getShell(), "Invalid code folder", ex.getMessage());
            return false;
        }
    }
    private static VisualSystemModel readExportDesign(Path folder) throws IOException {
        try (var stream = Files.newInputStream(folder.resolve("design.zewsystem"))) {
            byte[] bytes = stream.readNBytes(VisualSystemModel.MAX_TEXT * 4 + 1);
            if (bytes.length > VisualSystemModel.MAX_TEXT * 4)
                throw new IllegalArgumentException("Export design is too large.");
            return VisualSystemModel.parse(StandardCharsets.UTF_8.newDecoder()
                    .decode(ByteBuffer.wrap(bytes)).toString());
        }
    }
    private void openSelectedThreadSource() {
        if (selected == null || model.node(selected).kind() != Kind.THREAD) return;
        if (sourceExport == null && !chooseSourceExport()) return;
        try {
            VisualSystemModel exported = readExportDesign(sourceExport);
            UUID id = selected;
            if (exported.nodes().stream().noneMatch(n -> n.id().equals(id) && n.kind() == Kind.THREAD))
                throw new IllegalArgumentException("Selected task is not in this export. Select another code folder or generate a new scaffold.");
            Path source = sourceExport.resolve("user_thread_" + id.toString().replace("-", "") + ".c");
            if (!Files.isRegularFile(source))
                throw new IOException("Thread source is missing: " + source);
            var workspaceFiles = org.eclipse.core.resources.ResourcesPlugin.getWorkspace().getRoot()
                    .findFilesForLocationURI(source.toUri());
            if (workspaceFiles.length == 1 && workspaceFiles[0].isAccessible())
                org.eclipse.ui.ide.IDE.openEditor(getSite().getPage(), workspaceFiles[0], true);
            else
                org.eclipse.ui.ide.IDE.openEditorOnFileStore(getSite().getPage(),
                        org.eclipse.core.filesystem.EFS.getLocalFileSystem().getStore(source.toUri()));
            status.setText("Opened code for " + model.node(id).name());
        } catch (IOException | CoreException | IllegalArgumentException | SecurityException ex) {
            MessageDialog.openError(getSite().getShell(), "Cannot open thread code", ex.getMessage());
        }
    }
    private void renameSelected() {
        if (selected == null) return;
        Node n = model.node(selected);
        InputDialog dialog = new InputDialog(getSite().getShell(), "Rename block", "Block name:",
                n.name(), value -> {
                    try { new Node(n.id(), n.kind(), value, n.x(), n.y()); return null; }
                    catch (IllegalArgumentException ex) { return ex.getMessage(); }
                });
        if (dialog.open() == Window.OK) change(() -> model.rename(n.id(), dialog.getValue()));
    }
    private void attachRuntime() {
        detachOverlay();
        try {
            var part = getSite().getPage().showView(ZephyrCpuLoadView.ID);
            if (!(part instanceof ZephyrCpuLoadView view)) throw new PartInitException("CPU Load view unavailable.");
            overlayView = view;
            view.addOverlayListener(overlayListener);
            getSite().getPage().activate(this);
        } catch (PartInitException ex) {
            detachOverlay();
            MessageDialog.openError(getSite().getShell(), "Runtime overlay", ex.getMessage());
        }
    }
    private void detachOverlay() {
        if (overlayView != null) overlayView.removeOverlayListener(overlayListener);
        overlayView = null;
        overlaySnapshot = null;
        overlayTrace = null; overlayBuild = null; overlayStamp = null;
        runtimeMapping.clear();
        observedRows = java.util.List.of(); runtimeRows = java.util.Map.of();
        if (overlayStatus != null && !overlayStatus.isDisposed()) {
            overlayStatus.setText("Runtime overlay detached.");
            refresh();
        }
    }
    private void receiveOverlay(ZephyrCpuLoadView.OverlaySnapshot snapshot) {
        if (canvas == null || canvas.isDisposed()) return;
        overlaySnapshot = null;
        observedRows = java.util.List.of(); runtimeRows = java.util.Map.of();
        if (snapshot == null) {
            overlayStatus.setText("Saved-trace overlay: waiting for a valid CPU Load result; no current values.");
        } else if (!file.getProject().equals(snapshot.project())) {
            runtimeMapping.clear(); overlayTrace = null; overlayBuild = null; overlayStamp = null;
            overlayStatus.setText("Saved-trace overlay: CPU Load belongs to a different project.");
        } else {
            var result = snapshot.result();
            if (!java.util.Objects.equals(overlayTrace, result.trace()) || !java.util.Objects.equals(overlayBuild, result.build())
                    || !java.util.Objects.equals(overlayStamp, snapshot.stamp()))
                runtimeMapping.clear();
            overlayTrace = result.trace(); overlayBuild = result.build(); overlayStamp = snapshot.stamp();
            try {
                observedRows = result.rows().stream().map(row ->
                        new io.github.niwantha33.zew.core.VisualRuntimeOverlay.Row(
                                row.name(), row.runningNs(), row.percentage())).toList();
                overlaySnapshot = snapshot;
                updateRuntimeProjection();
            } catch (IllegalArgumentException ex) {
                observedRows = java.util.List.of(); runtimeRows = java.util.Map.of();
                overlaySnapshot = null;
                overlayStatus.setText("Saved-trace overlay unavailable: invalid CPU evidence.");
            }
        }
        refresh();
    }
    private void updateRuntimeProjection() {
        if (overlaySnapshot == null) {
            runtimeRows = java.util.Map.of();
            return;
        }
        runtimeRows = io.github.niwantha33.zew.core.VisualRuntimeOverlay.project(model, runtimeMapping, observedRows);
        var result = overlaySnapshot.result();
        overlayStatus.setText("Historical saved CTF (not live target state): " + runtimeRows.size()
                + " mapped | " + result.startNs() + "–" + result.endNs() + " ns | " + result.trace()
                + " | build: " + result.build());
    }
    private void inspectRuntimeTiming() {
        if (selected == null || model.node(selected).kind() != Kind.THREAD) return;
        var settings = model.threadSettings(selected);
        if (settings.isEmpty()) return;
        try {
            var view = getSite().getPage().showView(ZephyrTaskDriftView.ID);
            if (view instanceof ZephyrTaskDriftView drift)
                drift.configureDesignTask(file.getProject(), model.node(selected).name(), settings.get());
        } catch (PartInitException ex) {
            MessageDialog.openError(getSite().getShell(), "Cannot open task timing analysis", ex.getMessage());
        }
    }
    private void mapRuntimeThread() {
        if (overlaySnapshot == null || selected == null || model.node(selected).kind() != Kind.THREAD) return;
        UUID id = selected;
        var snapshot = overlaySnapshot;
        var choices = new java.util.ArrayList<String>();
        choices.add("(Clear mapping)");
        for (String name : io.github.niwantha33.zew.core.VisualRuntimeOverlay.eligibleNames(observedRows))
            if (!runtimeMapping.containsValue(name) || name.equals(runtimeMapping.get(id))) choices.add(name);
        // Integer choices distinguish an actual trace label from the clear action.
        var picker = new ElementListSelectionDialog(getSite().getShell(), new LabelProvider() {
            @Override public String getText(Object element) { return choices.get((Integer) element); }
        });
        picker.setTitle("Map runtime thread");
        picker.setMessage("Confirm the observed label for this thread. Names are not proof of identity.");
        picker.setElements(java.util.stream.IntStream.range(0, choices.size()).boxed().toArray());
        if (picker.open() != Window.OK || overlaySnapshot != snapshot || !id.equals(selected)) return;
        int choice = (Integer) picker.getFirstResult();
        if (choice == 0) runtimeMapping.remove(id);
        else runtimeMapping.put(id, choices.get(choice));
        updateRuntimeProjection();
        refresh();
    }
    private void importArchitecture() {
        if (!model.nodes().isEmpty()) {
            MessageDialog.openInformation(getSite().getShell(), "Import C architecture",
                    "Create a new empty system design before importing. Existing designs are never overwritten.");
            return;
        }
        DirectoryDialog chooser = new DirectoryDialog(getSite().getShell());
        chooser.setText("Select the application source directory (C and headers)");
        String selectedDirectory = chooser.open();
        if (selectedDirectory == null) return;
        var result = new java.util.concurrent.atomic.AtomicReference<io.github.niwantha33.zew.core.VisualSourceImporter.Result>();
        try {
            new org.eclipse.jface.dialogs.ProgressMonitorDialog(getSite().getShell()).run(true, false, monitor -> {
                monitor.beginTask("Discovering bounded source architecture", org.eclipse.core.runtime.IProgressMonitor.UNKNOWN);
                try {
                    result.set(io.github.niwantha33.zew.core.VisualSourceImporter.discover(
                            VisualSourceImportDialog.readSources(Path.of(selectedDirectory))));
                } catch (IOException | IllegalArgumentException | SecurityException ex) {
                    throw new java.lang.reflect.InvocationTargetException(ex);
                } finally { monitor.done(); }
            });
        } catch (java.lang.reflect.InvocationTargetException ex) {
            MessageDialog.openError(getSite().getShell(), "Source import failed", ex.getCause().getMessage());
            return;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return;
        }
        var imported = result.get();
        var review = new VisualSourceImportDialog(getSite().getShell(), imported);
        if (review.open() == Window.OK && !imported.model().nodes().isEmpty())
            change(() -> { model = imported.model(); selected = null; linkSource = null; });
    }
    private void editBehavior() {
        var dialog = new VisualBehaviorDialog(getSite().getShell(), model);
        if (dialog.open() == Window.OK) change(() -> model = dialog.result());
    }
    private void editThread() {
        if (selected == null || model.node(selected).kind() != Kind.THREAD) return;
        UUID id = selected;
        var dialog = new VisualThreadSettingsDialog(getSite().getShell(), model.node(id).name(),
                model.threadSettings(id).orElse(null));
        if (dialog.open() == Window.OK) change(() -> model.configureThread(id, dialog.result()));
    }
    private void clearThread() {
        if (selected == null || model.node(selected).kind() != Kind.THREAD) return;
        UUID id = selected;
        change(() -> model.clearThreadSettings(id));
    }
    private void editResource() {
        if (selected == null || !VisualSystemModel.isResource(model.node(selected).kind())) return;
        UUID id = selected;
        var dialog = new VisualResourceSettingsDialog(getSite().getShell(), model.node(id).kind(),
                model.resourceSettings(id).orElse(null));
        if (dialog.open() == Window.OK) change(() -> model.configureResource(id, dialog.result()));
    }
    private void clearResource() {
        if (selected == null || !VisualSystemModel.isResource(model.node(selected).kind())) return;
        UUID id = selected;
        change(() -> model.clearResourceSettings(id));
    }
    private static String time(long us) { return us == 0 ? "unspecified" : us + " µs"; }
    private void deleteSelected() {
        if (selected == null) return;
        UUID id = selected;
        change(() -> { model.remove(id); selected = null; linkSource = null; });
    }
    private void change(Runnable action) {
        String before = model.serialize();
        try {
            action.run();
            if (!before.equals(model.serialize())) {
                undo.add(before);
                if (undo.size() > 50) undo.remove(0);
                redo.clear();
                runtimeMapping.clear();
                updateRuntimeProjection();
                firePropertyChange(PROP_DIRTY);
            }
            status.setText("Design: " + model.nodes().size() + " blocks, " + model.links().size() + " connections");
        } catch (IllegalArgumentException ex) {
            status.setText(ex.getMessage());
        }
        refresh();
    }
    private void restore(java.util.List<String> from, java.util.List<String> to) {
        if (from.isEmpty()) return;
        to.add(model.serialize());
        model = VisualSystemModel.parse(from.remove(from.size() - 1));
        selected = null; linkSource = null; dragging = false;
        runtimeMapping.clear();
        updateRuntimeProjection();
        firePropertyChange(PROP_DIRTY);
        refresh();
    }
    private void revealSelection() {
        if (selected == null) return;
        Node n = model.node(selected);
        Point p = scroll.getOrigin();
        Rectangle r = scroll.getClientArea();
        int x = Math.min(p.x, pixel(n.x())), y = Math.min(p.y, pixel(n.y()));
        if (pixel(n.x() + WIDTH) > p.x + r.width) x = pixel(n.x() + WIDTH) - r.width;
        if (pixel(n.y() + HEIGHT) > p.y + r.height) y = pixel(n.y() + HEIGHT) - r.height;
        scroll.setOrigin(Math.max(0, x), Math.max(0, y));
        redrawMinimap();
    }
    private void refresh() {
        if (canvas == null || canvas.isDisposed()) return;
        int w = 650, h = 460;
        for (Node n : model.nodes()) {
            w = Math.max(w, n.x() + WIDTH + 80);
            h = Math.max(h, n.y() + HEIGHT + 80);
        }
        sceneWidth = w; sceneHeight = h;
        scroll.setMinSize(pixel(w), pixel(h));
        updateRoutes();
        boolean active = selected != null;
        rename.setEnabled(active); delete.setEnabled(active);
        connect.setEnabled(active); disconnect.setEnabled(active);
        undoButton.setEnabled(!undo.isEmpty()); redoButton.setEnabled(!redo.isEmpty());
        boolean thread = active && model.node(selected).kind() == Kind.THREAD;
        configureThread.setEnabled(thread);
        openThreadSource.setEnabled(thread);
        inspectRuntimeTiming.setEnabled(thread && model.threadSettings(selected).isPresent());
        mapRuntime.setEnabled(thread && overlaySnapshot != null);
        detachRuntime.setEnabled(overlayView != null);
        clearThread.setEnabled(thread && model.threadSettings(selected).isPresent());
        boolean resource = active && VisualSystemModel.isResource(model.node(selected).kind());
        configureResource.setEnabled(resource);
        clearResource.setEnabled(resource && model.resourceSettings(selected).isPresent());
        if (active) {
            Node n = model.node(selected);
            long incoming = model.links().stream().filter(l -> l.target().equals(n.id())).count();
            long outgoing = model.links().stream().filter(l -> l.source().equals(n.id())).count();
            String summary = n.kind() + "\n" + n.name() + "\n\nPosition: " + n.x() + ", " + n.y()
                    + "\nIncoming: " + incoming + "\nOutgoing: " + outgoing;
            if (thread) {
                var settings = model.threadSettings(n.id());
                if (settings.isEmpty()) summary += "\n\nThread settings: not configured";
                else {
                    var t = settings.get();
                    summary += "\n\nPriority: " + t.priority()
                            + (t.priority() < 0 ? " (cooperative)" : " (preemptible)")
                            + "\nActivation: " + t.activation()
                            + "\nInterval: " + (t.intervalUs() == 0 ? "not applicable" : time(t.intervalUs()))
                            + "\nDeadline: " + time(t.deadlineUs()) + "\nWCET: " + time(t.wcetUs())
                            + "\nStack: " + t.stackBytes() + " B"
                            + "\nTarget bounds: unverified";
                    for (String warning : t.warnings()) summary += "\nWarning: " + warning;
                }
            }
            if (resource) summary += "\n\n" + model.resourceSettings(n.id())
                    .map(VisualSystemModel.ResourceSettings::description).orElse("Resource settings: not configured");
            var incident = model.links().stream()
                    .filter(l -> l.source().equals(n.id()) || l.target().equals(n.id())).toList();
            for (Link link : incident.stream().limit(6).toList()) {
                boolean outgoingLink = link.source().equals(n.id());
                UUID other = outgoingLink ? link.target() : link.source();
                summary += "\n" + (outgoingLink ? "→ " : "← ") + model.node(other).name()
                        + ": " + operationLabel(link);
            }
            if (incident.size() > 6) summary += "\n… " + (incident.size() - 6) + " more connections";
            var evidence = model.sourceEvidence(n.id());
            if (evidence.isPresent()) {
                var source = evidence.get();
                summary += "\n\nHistorical lexical source: " + source.path() + ":" + source.line()
                        + "\n" + source.observation() + "\nSHA-256: " + source.sha256();
            }
            if (thread && overlayView != null) {
                var row = runtimeRows.get(n.id());
                summary += row == null ? "\n\nSaved CTF CPU: unavailable / unmapped"
                        : "\n\nSaved CTF thread: " + row.name() + "\nObserved running: " + row.runningNs()
                        + " ns\nObserved CPU: " + row.percentage().toPlainString() + "% (historical)";
            }
            details.setText(summary);
        } else details.setText("No block selected.");
        details.getParent().layout();
        canvas.redraw();
        redrawMinimap();
    }
    private int pixel(int logical) { return VisualCanvasGeometry.pixel(logical, zoom); }
    private int logical(int pixel) { return VisualCanvasGeometry.logical(pixel, zoom); }
    private java.util.List<Box> boxes() {
        return model.nodes().stream().map(n -> new Box(n.id(), n.x(), n.y())).toList();
    }
    private void setZoom(double value) {
        Point origin = scroll.getOrigin();
        Rectangle area = scroll.getClientArea();
        int cx = logical(origin.x + area.width / 2), cy = logical(origin.y + area.height / 2);
        zoom = VisualCanvasGeometry.zoom(value);
        zoomLabel.setText(Math.round(zoom * 100) + "%");
        zoomLabel.getParent().layout();
        scroll.setMinSize(pixel(sceneWidth), pixel(sceneHeight));
        scroll.setOrigin(Math.max(0, pixel(cx) - area.width / 2), Math.max(0, pixel(cy) - area.height / 2));
        canvas.redraw(); redrawMinimap();
    }
    private void fitCanvas() {
        Rectangle area = scroll.getClientArea();
        setZoom(Math.min((double)Math.max(1, area.width - 10) / sceneWidth,
                (double)Math.max(1, area.height - 10) / sceneHeight));
        scroll.setOrigin(0, 0); redrawMinimap();
    }
    private void autoLayout() {
        if (model.nodes().isEmpty()) return;
        var positions = VisualCanvasGeometry.layout(model);
        change(() -> positions.forEach((id, p) -> model.move(id, p.x(), p.y())));
        fitCanvas();
    }
    private void editSelectedProperties() {
        if (selected == null) return;
        Kind kind = model.node(selected).kind();
        if (kind == Kind.THREAD) editThread();
        else if (VisualSystemModel.isResource(kind)) editResource();
        else renameSelected();
    }
    private static MenuItem menuItem(Menu menu, String text, Runnable action) {
        MenuItem item = new MenuItem(menu, SWT.PUSH);
        item.setText(text); item.addListener(SWT.Selection, e -> action.run());
        return item;
    }
    private void installContextMenu() {
        Menu menu = new Menu(canvas);
        canvas.setMenu(menu);
        canvas.addListener(SWT.MenuDetect, e -> {
            if (e.detail != SWT.MENU_KEYBOARD) {
                Point point = canvas.toControl(e.x, e.y);
                Node node = hit(logical(point.x), logical(point.y));
                selected = node == null ? null : node.id();
            }
            dragging = false; panning = false; canvas.setCapture(false);
            refresh();
        });
        menu.addListener(SWT.Show, e -> {
            for (MenuItem item : menu.getItems()) item.dispose();
            boolean active = selected != null;
            menuItem(menu, "Properties…", this::editSelectedProperties).setEnabled(active);
            menuItem(menu, "Open thread code…", this::openSelectedThreadSource)
                    .setEnabled(active && model.node(selected).kind() == Kind.THREAD);
            menuItem(menu, "Rename…", this::renameSelected).setEnabled(active);
            menuItem(menu, "Connect to…", () -> beginLink(false)).setEnabled(active);
            menuItem(menu, "Disconnect from…", () -> beginLink(true)).setEnabled(active);
            menuItem(menu, "Delete block", this::deleteSelected).setEnabled(active);
            new MenuItem(menu, SWT.SEPARATOR);
            menuItem(menu, "Undo", () -> restore(undo, redo)).setEnabled(!undo.isEmpty());
            menuItem(menu, "Redo", () -> restore(redo, undo)).setEnabled(!redo.isEmpty());
            menuItem(menu, "Auto layout", this::autoLayout);
            menuItem(menu, "Fit canvas", this::fitCanvas);
        });
    }
    private void updateRoutes() {
        var positions = boxes();
        var edges = VisualCanvasGeometry.edges(model.links());
        if (positions.equals(routedBoxes) && edges.equals(routedEdges)) return;
        var byId = new java.util.HashMap<UUID, Box>();
        positions.forEach(b -> byId.put(b.id(), b));
        var calculated = new java.util.LinkedHashMap<Edge, Route>();
        for (Edge edge : edges)
            calculated.put(edge, VisualCanvasGeometry.route(byId.get(edge.source()), byId.get(edge.target()), positions));
        routedBoxes = positions; routedEdges = edges; routes = calculated;
    }
    private void redrawMinimap() {
        if (minimap != null && !minimap.isDisposed()) minimap.redraw();
    }
    private double mapScale() {
        Rectangle area = minimap.getClientArea();
        return Math.max(0.0001, Math.min((double)Math.max(1, area.width - 8) / sceneWidth,
                (double)Math.max(1, area.height - 8) / sceneHeight));
    }
    private void paintMinimap(GC gc) {
        var display = minimap.getDisplay();
        double scale = mapScale();
        gc.setBackground(display.getSystemColor(SWT.COLOR_LIST_BACKGROUND));
        gc.fillRectangle(minimap.getClientArea());
        for (Node n : model.nodes()) {
            gc.setBackground(display.getSystemColor(kindColor(n.kind())));
            gc.fillRectangle(4 + (int)(n.x()*scale), 4 + (int)(n.y()*scale),
                    Math.max(2,(int)(WIDTH*scale)), Math.max(2,(int)(HEIGHT*scale)));
        }
        Point origin = scroll.getOrigin();
        Rectangle viewport = scroll.getClientArea();
        gc.setForeground(display.getSystemColor(SWT.COLOR_LIST_FOREGROUND));
        gc.setLineWidth(2);
        gc.drawRectangle(4 + (int)(logical(origin.x)*scale), 4 + (int)(logical(origin.y)*scale),
                Math.max(1,(int)(Math.min(sceneWidth,logical(viewport.width))*scale)),
                Math.max(1,(int)(Math.min(sceneHeight,logical(viewport.height))*scale)));
    }
    private static int kindColor(Kind kind) {
        return switch (kind) {
            case THREAD -> SWT.COLOR_DARK_BLUE;
            case QUEUE -> SWT.COLOR_DARK_CYAN;
            case MUTEX -> SWT.COLOR_DARK_MAGENTA;
            case SEMAPHORE -> SWT.COLOR_DARK_GREEN;
            case EVENT -> SWT.COLOR_DARK_YELLOW;
            case TIMER -> SWT.COLOR_DARK_RED;
            case COMPONENT -> SWT.COLOR_DARK_GRAY;
        };
    }
    private static String fitted(GC gc, String value, int width) {
        if (gc.textExtent(value).x <= width) return value;
        while (!value.isEmpty() && gc.textExtent(value + "…").x > width)
            value = value.substring(0, value.offsetByCodePoints(value.length(), -1));
        return value + "…";
    }
    private String configuration(Node n) {
        if (n.kind() == Kind.THREAD)
            return model.threadSettings(n.id()).map(t -> "P=" + t.priority() + "  •  "
                    + (t.intervalUs() == 0 ? t.activation().name() : t.intervalUs() + " µs"))
                    .orElse("Not configured");
        if (VisualSystemModel.isResource(n.kind()))
            return model.resourceSettings(n.id()).map(VisualSystemModel.ResourceSettings::description)
                    .orElse("Not configured");
        return "Architecture component";
    }
    private void paint(GC gc) {
        var display = canvas.getDisplay();
        Rectangle deviceClip = gc.getClipping();
        Rectangle clip = new Rectangle(logical(deviceClip.x)-2, logical(deviceClip.y)-2,
                logical(deviceClip.width)+5, logical(deviceClip.height)+5);
        Transform transform = new Transform(display);
        try {
            transform.scale((float)zoom, (float)zoom);
            gc.setTransform(transform);
            gc.setAntialias(SWT.ON);
            if (grid) {
                gc.setForeground(display.getSystemColor(SWT.COLOR_WIDGET_NORMAL_SHADOW));
                int step = VisualCanvasGeometry.GRID;
                for (int x = Math.max(0, clip.x / step * step); x < clip.x + clip.width; x += step)
                    for (int y = Math.max(0, clip.y / step * step); y < clip.y + clip.height; y += step)
                        gc.drawPoint(x, y);
            }
            for (var entry : routes.entrySet()) {
                Edge edge = entry.getKey();
                Route route = entry.getValue();
                // During a drag use a cheap preview only for incident edges; full routes update on release.
                if (dragging && (edge.source().equals(selected) || edge.target().equals(selected))) {
                    Rectangle a = rect(model.node(edge.source())), b = rect(model.node(edge.target()));
                    gc.setForeground(canvas.getForeground()); gc.setLineStyle(SWT.LINE_DASH);
                    gc.drawLine(a.x + WIDTH/2, a.y + HEIGHT/2, b.x + WIDTH/2, b.y + HEIGHT/2);
                    gc.setLineStyle(SWT.LINE_SOLID); continue;
                }
                boolean active = edge.source().equals(selected) || edge.target().equals(selected);
                gc.setForeground(display.getSystemColor(active ? SWT.COLOR_LIST_SELECTION : SWT.COLOR_WIDGET_DARK_SHADOW));
                gc.setLineWidth(active ? 3 : 1);
                gc.setLineStyle(route.obstructed() ? SWT.LINE_DASH : SWT.LINE_SOLID);
                var points = route.points();
                int longest = 1, distance = -1;
                for (int i = 1; i < points.size(); i++) {
                    var a = points.get(i-1); var b = points.get(i);
                    gc.drawLine(a.x(), a.y(), b.x(), b.y());
                    int length = Math.abs(a.x()-b.x()) + Math.abs(a.y()-b.y());
                    if (length > distance) { distance = length; longest = i; }
                }
                gc.setLineStyle(SWT.LINE_SOLID);
                if (points.size() >= 2) {
                    var a = points.get(points.size()-2); var b = points.getLast();
                    double angle = Math.atan2(b.y()-a.y(), b.x()-a.x());
                    for (double side : new double[]{-0.5, 0.5})
                        gc.drawLine(b.x(), b.y(), b.x()-(int)Math.round(10*Math.cos(angle+side)),
                                b.y()-(int)Math.round(10*Math.sin(angle+side)));
                    var first = points.get(longest-1); var last = points.get(longest);
                    String label = edge.operations().size() == 1 ? operationLabel(edge.operations().getFirst())
                            : edge.operations().size() + " operations";
                    if (route.obstructed()) label += " (!)"; 
                    if (zoom >= 0.75 && distance >= 30) {
                        gc.setBackground(canvas.getBackground()); gc.setForeground(canvas.getForeground());
                        gc.drawText(label, (first.x()+last.x())/2 - gc.textExtent(label).x/2,
                                (first.y()+last.y())/2 - 18, false);
                    }
                }
            }
            for (Node n : model.nodes()) {
                Rectangle r = rect(n);
                if (!clip.intersects(r)) continue;
                boolean selectedBlock = n.id().equals(selected) || n.id().equals(linkSource);
                gc.setBackground(display.getSystemColor(SWT.COLOR_LIST_BACKGROUND));
                gc.fillRoundRectangle(r.x, r.y, WIDTH, HEIGHT, 14, 14);
                gc.setBackground(display.getSystemColor(kindColor(n.kind())));
                gc.fillRoundRectangle(r.x+1, r.y+1, WIDTH-2, 23, 12, 12);
                gc.fillRectangle(r.x+1, r.y+13, WIDTH-2, 11);
                gc.setForeground(display.getSystemColor(SWT.COLOR_WHITE));
                gc.drawText(fitted(gc, n.kind().name(), WIDTH-20), r.x+10, r.y+4, true);
                gc.setForeground(display.getSystemColor(selectedBlock ? SWT.COLOR_LIST_SELECTION : SWT.COLOR_WIDGET_DARK_SHADOW));
                gc.setLineWidth(selectedBlock ? 3 : 1);
                gc.drawRoundRectangle(r.x, r.y, WIDTH, HEIGHT, 14, 14);
                gc.setForeground(canvas.getForeground());
                gc.drawText(fitted(gc, n.name(), WIDTH-20), r.x+10, r.y+29, true);
                var row = runtimeRows.get(n.id());
                String line = row == null ? configuration(n)
                        : "Saved CTF " + row.percentage().setScale(1, java.math.RoundingMode.HALF_UP).toPlainString() + "%";
                gc.drawText(fitted(gc, line, WIDTH-20), r.x+10, r.y+50, true);
                if (row != null) {
                    gc.setBackground(display.getSystemColor(SWT.COLOR_DARK_CYAN));
                    gc.fillRectangle(r.x+6, r.y+HEIGHT-7,
                            (int)Math.round((WIDTH-12)*row.percentage().doubleValue()/100.0), 4);
                }
            }
        } finally {
            gc.setTransform(null);
            transform.dispose();
        }
    }

    @Override public boolean isDirty() { return model != null && !model.serialize().equals(baseline); }
    @Override public boolean isSaveAsAllowed() { return false; }
    @Override public void doSaveAs() { }
    @Override public void doSave(IProgressMonitor monitor) {
        if (!isDirty()) return;
        try {
            if (file.getModificationStamp() != stamp || !file.isSynchronized(IResource.DEPTH_ZERO))
                throw new IllegalArgumentException("The design changed outside this editor. Reopen it before saving.");
            String data = model.serialize();
            file.setContents(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)),
                    IResource.KEEP_HISTORY, monitor);
            stamp = file.getModificationStamp();
            baseline = data;
            firePropertyChange(PROP_DIRTY);
        } catch (CoreException | IllegalArgumentException ex) {
            MessageDialog.openError(getSite().getShell(), "Save system design", ex.getMessage());
        }
    }
    @Override public void dispose() {
        if (overlayView != null) overlayView.removeOverlayListener(overlayListener);
        overlayView = null;
        super.dispose();
    }
    @Override public void setFocus() { if (canvas != null && !canvas.isDisposed()) canvas.setFocus(); }
}
