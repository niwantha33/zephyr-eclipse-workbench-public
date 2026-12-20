// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Design-only state machines and ordered interaction scenario, linked to architecture UUIDs. */
public final class VisualBehaviorModel {
    public static final int MAX_STATES = 128, MAX_TRANSITIONS = 256, MAX_MESSAGES = 256;
    private final VisualSystemModel system;
    private final List<State> states = new ArrayList<>();
    private final List<Transition> transitions = new ArrayList<>();
    private final List<Message> messages = new ArrayList<>();

    VisualBehaviorModel(VisualSystemModel system) { this.system = system; }

    public record State(UUID id, UUID thread, String name, boolean initial) {
        public State { Objects.requireNonNull(id); Objects.requireNonNull(thread); validateLabel(name); }
    }
    public record Transition(UUID id, UUID from, UUID to, String trigger) {
        public Transition { Objects.requireNonNull(id); Objects.requireNonNull(from); Objects.requireNonNull(to); validateLabel(trigger); }
    }
    public record Message(UUID id, UUID source, UUID target, String label) {
        public Message { Objects.requireNonNull(id); Objects.requireNonNull(source); Objects.requireNonNull(target); validateLabel(label); }
    }
    private static void validateLabel(String s) {
        if (s == null || s.isBlank() || s.length() > 80 || s.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Enter 1–80 printable characters.");
    }
    public List<State> states() { return List.copyOf(states); }
    public List<Transition> transitions() { return List.copyOf(transitions); }
    public List<Message> messages() { return List.copyOf(messages); }
    public State state(UUID id) {
        return states.stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown state."));
    }
    private boolean used(UUID id) {
        return states.stream().anyMatch(s -> s.id().equals(id))
                || transitions.stream().anyMatch(t -> t.id().equals(id))
                || messages.stream().anyMatch(m -> m.id().equals(id));
    }
    public State addState(UUID thread, String name) {
        State state = new State(UUID.randomUUID(), thread, name,
                states.stream().noneMatch(s -> s.thread().equals(thread)));
        insert(state);
        return state;
    }
    private void insert(State state) {
        if (system.node(state.thread()).kind() != VisualSystemModel.Kind.THREAD)
            throw new IllegalArgumentException("State machine owner must be a thread.");
        if (states.size() >= MAX_STATES || used(state.id()))
            throw new IllegalArgumentException("State limit or duplicate behavior ID.");
        if (states.stream().anyMatch(s -> s.thread().equals(state.thread())
                && (s.name().equals(state.name()) || (s.initial() && state.initial()))))
            throw new IllegalArgumentException("Duplicate state name or initial state for this thread.");
        states.add(state);
    }
    public void setInitial(UUID id) {
        State selected = state(id);
        for (int i = 0; i < states.size(); i++) {
            State s = states.get(i);
            if (s.thread().equals(selected.thread()))
                states.set(i, new State(s.id(), s.thread(), s.name(), s.id().equals(id)));
        }
    }
    public void renameState(UUID id, String name) {
        State s = state(id);
        State replacement = new State(id, s.thread(), name, s.initial());
        if (states.stream().anyMatch(other -> !other.id().equals(id)
                && other.thread().equals(s.thread()) && other.name().equals(name)))
            throw new IllegalArgumentException("Duplicate state name for this thread.");
        states.set(states.indexOf(s), replacement);
    }
    public void removeState(UUID id) {
        State s = state(id);
        states.remove(s);
        transitions.removeIf(t -> t.from().equals(id) || t.to().equals(id));
    }
    public Transition addTransition(UUID from, UUID to, String trigger) {
        Transition t = new Transition(UUID.randomUUID(), from, to, trigger);
        insert(t);
        return t;
    }
    private void insert(Transition t) {
        if (!state(t.from()).thread().equals(state(t.to()).thread()))
            throw new IllegalArgumentException("Transitions cannot cross thread state machines.");
        if (transitions.size() >= MAX_TRANSITIONS || used(t.id()))
            throw new IllegalArgumentException("Transition limit or duplicate behavior ID.");
        if (transitions.stream().anyMatch(old -> old.from().equals(t.from())
                && old.to().equals(t.to()) && old.trigger().equals(t.trigger())))
            throw new IllegalArgumentException("Duplicate transition.");
        transitions.add(t);
    }
    public void removeTransition(UUID id) {
        if (!transitions.removeIf(t -> t.id().equals(id)))
            throw new IllegalArgumentException("Unknown transition.");
    }
    public Message addMessage(UUID source, UUID target, String label) {
        Message m = new Message(UUID.randomUUID(), source, target, label);
        insert(m);
        return m;
    }
    private void insert(Message m) {
        system.node(m.source()); system.node(m.target());
        if (messages.size() >= MAX_MESSAGES || used(m.id()))
            throw new IllegalArgumentException("Message limit or duplicate behavior ID.");
        messages.add(m);
    }
    public void removeMessage(UUID id) {
        if (!messages.removeIf(m -> m.id().equals(id)))
            throw new IllegalArgumentException("Unknown message.");
    }
    public void moveMessage(UUID id, int delta) {
        if (delta != -1 && delta != 1) throw new IllegalArgumentException("Move one step at a time.");
        for (int i = 0; i < messages.size(); i++) if (messages.get(i).id().equals(id)) {
            int j = i + delta;
            if (j >= 0 && j < messages.size()) java.util.Collections.swap(messages, i, j);
            return;
        }
        throw new IllegalArgumentException("Unknown message.");
    }
    void removeNode(UUID id) {
        for (State s : states()) if (s.thread().equals(id)) removeState(s.id());
        messages.removeIf(m -> m.source().equals(id) || m.target().equals(id));
    }
    void appendRecords(StringBuilder out) {
        for (State s : states) out.append("S\t").append(s.id()).append('\t').append(s.thread())
                .append('\t').append(s.initial() ? "1" : "0").append('\t').append(s.name()).append('\n');
        for (Transition t : transitions) out.append("X\t").append(t.id()).append('\t').append(t.from())
                .append('\t').append(t.to()).append('\t').append(t.trigger()).append('\n');
        for (Message m : messages) out.append("M\t").append(m.id()).append('\t').append(m.source())
                .append('\t').append(m.target()).append('\t').append(m.label()).append('\n');
    }
    void loadRecords(List<String[]> records) {
        // States are loaded first so order in the input cannot create dangling references.
        for (String[] f : records) if ("S".equals(f[0])) {
            if (!"0".equals(f[3]) && !"1".equals(f[3])) throw new IllegalArgumentException("Invalid initial flag.");
            insert(new State(UUID.fromString(f[1]), UUID.fromString(f[2]), f[4], "1".equals(f[3])));
        }
        for (String[] f : records) if ("X".equals(f[0]))
            insert(new Transition(UUID.fromString(f[1]), UUID.fromString(f[2]), UUID.fromString(f[3]), f[4]));
        for (String[] f : records) if ("M".equals(f[0]))
            insert(new Message(UUID.fromString(f[1]), UUID.fromString(f[2]), UUID.fromString(f[3]), f[4]));
    }
}
