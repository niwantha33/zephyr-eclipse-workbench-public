// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualBehaviorModel;
import io.github.niwantha33.zew.core.VisualBehaviorModel.*;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.Kind;
import io.github.niwantha33.zew.core.VisualSystemModel.Node;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;

/** Native graphical behavior editor. The original design is untouched until OK. */
final class VisualBehaviorDialog extends TitleAreaDialog {
    private final VisualSystemModel draft;
    private final VisualBehaviorModel behavior;
    private List<Node> owners = List.of();
    private List<State> shownStates = List.of();
    private List<Transition> shownTransitions = List.of();
    private Combo thread;
    private org.eclipse.swt.widgets.List stateList, transitionList, messageList;
    private Canvas stateCanvas, sequenceCanvas;
    private ScrolledComposite stateScroll, sequenceScroll;
    private Label stateStatus, sequenceStatus;
    private static final int SW = 144, SH = 52, SX = 224, SY = 116, COLS = 3;
    private static final int LANE = 112, ROW = 50;

    VisualBehaviorDialog(Shell shell, VisualSystemModel original) {
        super(shell);
        draft = VisualSystemModel.parse(original.serialize());
        behavior = draft.behavior();
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }
    VisualSystemModel result() { return draft; }
    @Override protected Control createDialogArea(Composite parent) {
        setTitle("Visual behavior designer");
        setMessage("Model intended states and message order. Diagrams do not execute or prove runtime behavior.");
        Composite area = (Composite) super.createDialogArea(parent);
        TabFolder tabs = new TabFolder(area, SWT.NONE);
        GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
        data.widthHint = 920;
        data.heightHint = 560;
        tabs.setLayoutData(data);
        createStates(tabs);
        createSequence(tabs);
        refreshStates();
        refreshSequence();
        return area;
    }
    private static GridData fill() { return new GridData(SWT.FILL, SWT.CENTER, true, false); }
    private static GridData expand() { return new GridData(SWT.FILL, SWT.FILL, true, true); }
    private static Button button(Composite parent, String text, Runnable action) {
        Button b = new Button(parent, SWT.PUSH);
        b.setText(text);
        b.addListener(SWT.Selection, e -> action.run());
        return b;
    }
    private static Composite tab(TabFolder tabs, String name) {
        TabItem item = new TabItem(tabs, SWT.NONE);
        Composite p = new Composite(tabs, SWT.NONE);
        p.setLayout(new GridLayout(1, false));
        item.setText(name); item.setControl(p);
        return p;
    }
    private void createStates(TabFolder tabs) {
        Composite p = tab(tabs, "State machines");
        Composite header = new Composite(p, SWT.NONE);
        header.setLayoutData(fill()); header.setLayout(new GridLayout(2, false));
        new Label(header, SWT.NONE).setText("Thread owner");
        thread = new Combo(header, SWT.READ_ONLY);
        thread.setLayoutData(fill());
        owners = draft.nodes().stream().filter(n -> n.kind() == Kind.THREAD).toList();
        thread.setItems(owners.stream().map(VisualBehaviorDialog::nodeLabel).toArray(String[]::new));
        if (!owners.isEmpty()) thread.select(0);
        thread.addListener(SWT.Selection, e -> refreshStates());
        SashForm split = new SashForm(p, SWT.HORIZONTAL | SWT.SMOOTH);
        split.setLayoutData(expand());
        Composite controls = new Composite(split, SWT.NONE);
        controls.setLayout(new GridLayout(1, false));
        new Label(controls, SWT.NONE).setText("States (click a diagram block to select)");
        stateList = new org.eclipse.swt.widgets.List(controls, SWT.BORDER | SWT.V_SCROLL | SWT.SINGLE);
        stateList.setLayoutData(expand());
        stateList.addListener(SWT.Selection, e -> stateCanvas.redraw());
        Composite stateButtons = new Composite(controls, SWT.NONE);
        stateButtons.setLayoutData(fill()); stateButtons.setLayout(new GridLayout(2, true));
        button(stateButtons, "Add state", this::addState).setLayoutData(fill());
        button(stateButtons, "Rename", this::renameState).setLayoutData(fill());
        button(stateButtons, "Set initial", () -> withState(s -> behavior.setInitial(s.id()))).setLayoutData(fill());
        button(stateButtons, "Delete state", this::removeState).setLayoutData(fill());
        new Label(controls, SWT.NONE).setText("Transitions");
        transitionList = new org.eclipse.swt.widgets.List(controls, SWT.BORDER | SWT.V_SCROLL | SWT.SINGLE);
        transitionList.setLayoutData(expand());
        Composite transitions = new Composite(controls, SWT.NONE);
        transitions.setLayoutData(fill()); transitions.setLayout(new GridLayout(2, true));
        button(transitions, "Add transition", this::addTransition).setLayoutData(fill());
        button(transitions, "Delete transition", this::removeTransition).setLayoutData(fill());

        stateScroll = new ScrolledComposite(split, SWT.BORDER | SWT.H_SCROLL | SWT.V_SCROLL);
        stateCanvas = canvas(stateScroll);
        stateCanvas.addPaintListener(e -> paintStates(e.gc));
        stateCanvas.addListener(SWT.MouseDown, e -> {
            for (int i = 0; i < shownStates.size(); i++) if (stateRect(i).contains(e.x, e.y)) {
                stateList.select(i); stateCanvas.redraw(); break;
            }
        });
        split.setWeights(new int[] {35, 65});
        stateStatus = new Label(p, SWT.WRAP); stateStatus.setLayoutData(fill());
    }
    private void createSequence(TabFolder tabs) {
        Composite p = tab(tabs, "Sequence diagram");
        Label heading = new Label(p, SWT.WRAP);
        heading.setText("One ordered interaction scenario per architecture. Participants are existing architecture blocks.");
        heading.setLayoutData(fill());
        SashForm split = new SashForm(p, SWT.HORIZONTAL | SWT.SMOOTH);
        split.setLayoutData(expand());
        Composite controls = new Composite(split, SWT.NONE);
        controls.setLayout(new GridLayout(1, false));
        messageList = new org.eclipse.swt.widgets.List(controls, SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL | SWT.SINGLE);
        messageList.setLayoutData(expand());
        Composite buttons = new Composite(controls, SWT.NONE);
        buttons.setLayoutData(fill()); buttons.setLayout(new GridLayout(2, true));
        button(buttons, "Add message", this::addMessage).setLayoutData(fill());
        button(buttons, "Delete message", this::removeMessage).setLayoutData(fill());
        button(buttons, "Move up", () -> moveMessage(-1)).setLayoutData(fill());
        button(buttons, "Move down", () -> moveMessage(1)).setLayoutData(fill());
        sequenceScroll = new ScrolledComposite(split, SWT.BORDER | SWT.H_SCROLL | SWT.V_SCROLL);
        sequenceCanvas = canvas(sequenceScroll);
        sequenceCanvas.addPaintListener(e -> paintSequence(e.gc));
        split.setWeights(new int[] {35, 65});
        sequenceStatus = new Label(p, SWT.WRAP); sequenceStatus.setLayoutData(fill());
    }
    private static Canvas canvas(ScrolledComposite scroll) {
        Canvas c = new Canvas(scroll, SWT.NONE);
        c.setBackground(scroll.getDisplay().getSystemColor(SWT.COLOR_LIST_BACKGROUND));
        c.setForeground(scroll.getDisplay().getSystemColor(SWT.COLOR_LIST_FOREGROUND));
        scroll.setContent(c); scroll.setExpandHorizontal(true); scroll.setExpandVertical(true);
        return c;
    }
    private static String nodeLabel(Node n) { return n.name() + " [" + n.kind() + " " + shortId(n.id()) + "]"; }
    private static String shortId(UUID id) { return id.toString().substring(0, 8); }
    private <T> T choose(String title, String message, List<T> values, Function<T, String> label) {
        if (values.isEmpty()) { setErrorMessage("No eligible entries."); return null; }
        var dialog = new ElementListSelectionDialog(getShell(), new LabelProvider() {
            @Override public String getText(Object element) {
                int index = (Integer) element;
                return label.apply(values.get(index));
            }
        });
        dialog.setTitle(title); dialog.setMessage(message);
        dialog.setElements(java.util.stream.IntStream.range(0, values.size()).boxed().toArray());
        return dialog.open() == Window.OK ? values.get((Integer) dialog.getFirstResult()) : null;
    }
    private String prompt(String title, String message, String initial) {
        InputDialog dialog = new InputDialog(getShell(), title, message, initial, value ->
                value.isBlank() || value.length() > 80 || value.codePoints().anyMatch(Character::isISOControl)
                        ? "Enter 1–80 printable characters." : null);
        return dialog.open() == Window.OK ? dialog.getValue() : null;
    }
    private UUID owner() {
        int i = thread.getSelectionIndex();
        return i < 0 ? null : owners.get(i).id();
    }
    private State selectedState() {
        int i = stateList.getSelectionIndex();
        return i < 0 ? null : shownStates.get(i);
    }
    private Message selectedMessage() {
        int i = messageList.getSelectionIndex();
        return i < 0 ? null : behavior.messages().get(i);
    }
    private void mutate(Runnable edit, Runnable refresh) {
        try { edit.run(); setErrorMessage(null); refresh.run(); }
        catch (IllegalArgumentException ex) { setErrorMessage(ex.getMessage()); }
    }
    private void addState() {
        UUID owner = owner();
        if (owner == null) { setErrorMessage("Add a thread to the architecture first."); return; }
        String name = prompt("Add state", "State name", "");
        if (name != null) mutate(() -> behavior.addState(owner, name), this::refreshStates);
    }
    private void withState(java.util.function.Consumer<State> edit) {
        State s = selectedState();
        if (s == null) { setErrorMessage("Select a state first."); return; }
        mutate(() -> edit.accept(s), this::refreshStates);
    }
    private void renameState() {
        State s = selectedState();
        if (s == null) { setErrorMessage("Select a state first."); return; }
        String name = prompt("Rename state", "State name", s.name());
        if (name != null) mutate(() -> behavior.renameState(s.id(), name), this::refreshStates);
    }
    private void removeState() {
        State s = selectedState();
        if (s == null) { setErrorMessage("Select a state first."); return; }
        if (MessageDialog.openQuestion(getShell(), "Delete state", "Delete state and its incident transitions?"))
            mutate(() -> behavior.removeState(s.id()), this::refreshStates);
    }
    private void addTransition() {
        State from = choose("Transition source", "Choose source state", shownStates, State::name);
        if (from == null) return;
        State to = choose("Transition destination", "Choose destination state", shownStates, State::name);
        if (to == null) return;
        String trigger = prompt("Transition label", "Event / condition (documentation only)", "");
        if (trigger != null) mutate(() -> behavior.addTransition(from.id(), to.id(), trigger), this::refreshStates);
    }
    private void removeTransition() {
        int i = transitionList.getSelectionIndex();
        if (i < 0) { setErrorMessage("Select a transition first."); return; }
        UUID id = shownTransitions.get(i).id();
        mutate(() -> behavior.removeTransition(id), this::refreshStates);
    }
    private void addMessage() {
        List<Node> nodes = draft.nodes();
        Node source = choose("Message source", "Choose sender", nodes, VisualBehaviorDialog::nodeLabel);
        if (source == null) return;
        Node target = choose("Message target", "Choose receiver", nodes, VisualBehaviorDialog::nodeLabel);
        if (target == null) return;
        String label = prompt("Message label", "Interaction description (documentation only)", "");
        if (label != null) mutate(() -> behavior.addMessage(source.id(), target.id(), label), this::refreshSequence);
    }
    private void removeMessage() {
        Message m = selectedMessage();
        if (m == null) { setErrorMessage("Select a message first."); return; }
        mutate(() -> behavior.removeMessage(m.id()), this::refreshSequence);
    }
    private void moveMessage(int delta) {
        Message m = selectedMessage();
        if (m == null) { setErrorMessage("Select a message first."); return; }
        mutate(() -> behavior.moveMessage(m.id(), delta), () -> {
            refreshSequence(); messageList.select(behavior.messages().indexOf(m));
        });
    }
    private void refreshStates() {
        UUID owner = owner();
        shownStates = behavior.states().stream().filter(s -> s.thread().equals(owner)).toList();
        shownTransitions = behavior.transitions().stream()
                .filter(t -> behavior.state(t.from()).thread().equals(owner)).toList();
        stateList.setItems(shownStates.stream().map(s -> (s.initial() ? "[Initial] " : "") + s.name()).toArray(String[]::new));
        transitionList.setItems(shownTransitions.stream().map(t -> behavior.state(t.from()).name() + " → "
                + behavior.state(t.to()).name() + ": " + t.trigger()).toArray(String[]::new));
        stateScroll.setMinSize(COLS * SX + 40, Math.max(300, ((shownStates.size() + COLS - 1) / COLS) * SY + 60));
        stateStatus.setText(owner == null ? "No thread selected." : shownStates.size() + " states, "
                + shownTransitions.size() + " transitions"
                + (shownStates.stream().noneMatch(State::initial) ? "; no initial state declared." : "."));
        stateStatus.getParent().layout(); stateCanvas.redraw();
    }
    private Map<UUID, Integer> lanes() {
        Map<UUID, Integer> lanes = new LinkedHashMap<>();
        for (Message m : behavior.messages()) {
            lanes.computeIfAbsent(m.source(), k -> lanes.size());
            lanes.computeIfAbsent(m.target(), k -> lanes.size());
        }
        return lanes;
    }
    private void refreshSequence() {
        List<Message> messages = behavior.messages();
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            Message m = messages.get(i);
            rows.add((i + 1) + ". " + draft.node(m.source()).name() + " → " + draft.node(m.target()).name() + ": " + m.label());
        }
        messageList.setItems(rows.toArray(String[]::new));
        sequenceScroll.setMinSize(Math.max(400, lanes().size() * LANE + 40), Math.max(300, messages.size() * ROW + 100));
        sequenceStatus.setText(messages.size() + " messages; order only, not elapsed time.");
        sequenceCanvas.redraw();
    }
    private static Rectangle stateRect(int i) { return new Rectangle(50 + (i % COLS) * SX, 38 + (i / COLS) * SY, SW, SH); }
    private static String fit(GC gc, String text, int width) {
        String result = text;
        while (!result.isEmpty() && gc.textExtent(result + (result.equals(text) ? "" : "…")).x > width)
            result = result.substring(0, result.offsetByCodePoints(result.length(), -1));
        return result.equals(text) ? result : result + "…";
    }
    private static void arrow(GC gc, int x1, int y1, int x2, int y2) {
        gc.drawLine(x1, y1, x2, y2);
        double a = Math.atan2(y2 - y1, x2 - x1);
        for (double side : new double[] {-0.5, 0.5})
            gc.drawLine(x2, y2, x2 - (int)Math.round(9 * Math.cos(a + side)), y2 - (int)Math.round(9 * Math.sin(a + side)));
    }
    private void paintStates(GC gc) {
        if (shownStates.isEmpty()) { gc.drawText("Add states to build this thread's state machine.", 20, 20, true); return; }
        Map<UUID, Rectangle> positions = new LinkedHashMap<>();
        for (int i = 0; i < shownStates.size(); i++) positions.put(shownStates.get(i).id(), stateRect(i));
        for (Transition t : shownTransitions) {
            Rectangle a = positions.get(t.from()), b = positions.get(t.to());
            if (t.from().equals(t.to())) {
                int x = a.x + a.width, y = a.y + 12;
                gc.drawLine(x, y, x + 28, y); gc.drawLine(x + 28, y, x + 28, y + 27);
                arrow(gc, x + 28, y + 27, x, y + 27);
                gc.drawText(fit(gc, t.trigger(), 100), x + 2, y - 18, true);
            } else {
                int ax = a.x + SW / 2, ay = a.y + SH / 2, bx = b.x + SW / 2, by = b.y + SH / 2;
                double vx = bx - ax, vy = by - ay;
                double f = Math.min(vx == 0 ? Double.POSITIVE_INFINITY : SW / (2 * Math.abs(vx)),
                        vy == 0 ? Double.POSITIVE_INFINITY : SH / (2 * Math.abs(vy)));
                int x1 = ax + (int)Math.round(vx * f), y1 = ay + (int)Math.round(vy * f);
                int x2 = bx - (int)Math.round(vx * f), y2 = by - (int)Math.round(vy * f);
                arrow(gc, x1, y1, x2, y2);
                gc.drawText(fit(gc, t.trigger(), 104), (x1 + x2) / 2 - 24, (y1 + y2) / 2 - 18, true);
            }
        }
        var display = stateCanvas.getDisplay();
        for (int i = 0; i < shownStates.size(); i++) {
            State s = shownStates.get(i); Rectangle r = stateRect(i);
            boolean selected = stateList.getSelectionIndex() == i;
            gc.setBackground(display.getSystemColor(selected ? SWT.COLOR_LIST_SELECTION : SWT.COLOR_WIDGET_BACKGROUND));
            gc.setForeground(display.getSystemColor(selected ? SWT.COLOR_LIST_SELECTION_TEXT : SWT.COLOR_WIDGET_FOREGROUND));
            gc.fillRoundRectangle(r.x, r.y, SW, SH, 12, 12);
            gc.drawRoundRectangle(r.x, r.y, SW, SH, 12, 12);
            gc.drawText(fit(gc, s.name(), SW - 16), r.x + 8, r.y + 8, true);
            if (s.initial()) gc.drawText("INITIAL", r.x + 8, r.y + 30, true);
            gc.setForeground(stateCanvas.getForeground());
            if (s.initial()) {
                gc.fillOval(r.x - 27, r.y + SH / 2 - 4, 8, 8);
                arrow(gc, r.x - 19, r.y + SH / 2, r.x, r.y + SH / 2);
            }
        }
    }
    private void paintSequence(GC gc) {
        List<Message> messages = behavior.messages();
        if (messages.isEmpty()) { gc.drawText("Add messages to create a sequence diagram.", 20, 20, true); return; }
        Map<UUID, Integer> lanes = lanes();
        int bottom = 74 + messages.size() * ROW;
        for (var lane : lanes.entrySet()) {
            int x = 20 + lane.getValue() * LANE;
            gc.drawRectangle(x, 12, LANE - 8, 38);
            Node n = draft.node(lane.getKey());
            gc.drawText(fit(gc, n.name(), LANE - 16), x + 4, 16, true);
            gc.drawText(fit(gc, n.kind().name(), LANE - 16), x + 4, 32, true);
            gc.setLineStyle(SWT.LINE_DASH);
            gc.drawLine(x + (LANE - 8) / 2, 50, x + (LANE - 8) / 2, bottom);
            gc.setLineStyle(SWT.LINE_SOLID);
        }
        for (int i = 0; i < messages.size(); i++) {
            Message m = messages.get(i);
            int x1 = 20 + lanes.get(m.source()) * LANE + (LANE - 8) / 2;
            int x2 = 20 + lanes.get(m.target()) * LANE + (LANE - 8) / 2;
            int y = 80 + i * ROW;
            String label = (i + 1) + ". " + m.label();
            if (x1 == x2) {
                gc.drawLine(x1, y, x1 + 30, y); gc.drawLine(x1 + 30, y, x1 + 30, y + 14);
                arrow(gc, x1 + 30, y + 14, x1, y + 14);
                gc.drawText(fit(gc, label, LANE - 16), x1 - 18, y - 18, true);
            } else {
                arrow(gc, x1, y, x2, y);
                gc.drawText(fit(gc, label, Math.abs(x2 - x1) - 10), Math.min(x1, x2) + 5, y - 18, true);
            }
        }
    }
}
