// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualBehaviorModel;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.Kind;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualBehaviorModelTest {
    @Test public void roundTripPreservesStatesTransitionsAndSequenceOrder() {
        var m = new VisualSystemModel();
        var t = m.add(Kind.THREAD, "Sensor", 0, 0);
        var q = m.add(Kind.QUEUE, "Data", 0, 0);
        m.configureResource(q.id(), new QueueSettings(4, 8, 4));
        m.connect(new Link(t.id(), q.id(), Operation.QUEUE_PUT, 0));
        var b = m.behavior();
        var idle = b.addState(t.id(), "Idle");
        var run = b.addState(t.id(), "Measure");
        b.addTransition(idle.id(), run.id(), "Timer");
        b.addTransition(run.id(), idle.id(), "Done");
        b.addTransition(run.id(), run.id(), "Retry");
        var first = b.addMessage(t.id(), q.id(), "Publish sample");
        var second = b.addMessage(t.id(), t.id(), "Update counter");
        b.moveMessage(second.id(), -1);
        b.setInitial(run.id());
        var copy = VisualSystemModel.parse(m.serialize());
        assertEquals(b.states(), copy.behavior().states());
        assertEquals(b.transitions(), copy.behavior().transitions());
        assertEquals(List.of(second, first), copy.behavior().messages());
        assertEquals(m.links(), copy.links());
        assertEquals(m.serialize(), copy.serialize());
    }
    @Test public void stateMachinesAreOwnedByThreadsAndNamesAreLocal() {
        var m = new VisualSystemModel();
        var a = m.add(Kind.THREAD, "A", 0, 0);
        var c = m.add(Kind.THREAD, "B", 0, 0);
        var q = m.add(Kind.QUEUE, "Q", 0, 0);
        var b = m.behavior();
        var one = b.addState(a.id(), "Idle");
        var two = b.addState(a.id(), "Busy");
        var other = b.addState(c.id(), "Idle");
        assertTrue(one.initial());
        assertTrue(other.initial());
        assertFalse(two.initial());
        assertThrows(IllegalArgumentException.class, () -> b.addState(q.id(), "Invalid"));
        assertThrows(IllegalArgumentException.class, () -> b.addState(a.id(), "Idle"));
        assertThrows(IllegalArgumentException.class, () -> b.renameState(two.id(), "Idle"));
        assertThrows(IllegalArgumentException.class, () -> b.addTransition(one.id(), other.id(), "Cross"));
        b.setInitial(two.id());
        assertFalse(b.state(one.id()).initial());
        assertTrue(b.state(two.id()).initial());
        assertTrue(b.state(other.id()).initial());
        b.renameState(two.id(), "Working");
        assertEquals("Working", b.state(two.id()).name());
    }
    @Test public void deletingArchitectureNodesAndStatesCleansReferences() {
        var m = new VisualSystemModel();
        var t = m.add(Kind.THREAD, "T", 0, 0);
        var q = m.add(Kind.QUEUE, "Q", 0, 0);
        var b = m.behavior();
        var s = b.addState(t.id(), "S");
        var r = b.addState(t.id(), "R");
        b.addTransition(s.id(), r.id(), "Go");
        b.addMessage(t.id(), q.id(), "Put");
        b.removeState(s.id());
        assertTrue(b.transitions().isEmpty());
        assertFalse(b.state(r.id()).initial());
        m.remove(q.id());
        assertTrue(b.messages().isEmpty());
        m.remove(t.id());
        assertTrue(b.states().isEmpty());
        assertEquals(m.serialize(), VisualSystemModel.parse(m.serialize()).serialize());
    }
    @Test public void rejectsMalformedAndDanglingBehaviorRecords() {
        var m = new VisualSystemModel();
        var t = m.add(Kind.THREAD, "T", 0, 0);
        var b = m.behavior();
        var s = b.addState(t.id(), "S");
        String base = m.serialize();
        String state = "S\t" + UUID.randomUUID() + "\t" + t.id() + "\t";
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(base + state + "1\tSecond\n"));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(base + state + "true\tSecond\n"));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(base + "S\t" + s.id() + "\t" + t.id() + "\t0\tOther\n"));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(base + "X\t" + UUID.randomUUID() + "\t" + s.id() + "\t" + UUID.randomUUID() + "\tGo\n"));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(base + "M\t" + UUID.randomUUID() + "\t" + t.id() + "\t" + UUID.randomUUID() + "\tSend\n"));
        assertThrows(IllegalArgumentException.class, () -> b.addState(t.id(), "bad\tlabel"));
        assertEquals(base, m.serialize());
    }
    @Test public void legacySchemasDoNotInventBehavior() {
        UUID t = UUID.randomUUID(), q = UUID.randomUUID();
        String nodes = "N\t" + t + "\tTHREAD\t0\t0\tT\nN\t" + q + "\tQUEUE\t1\t1\tQ\n";
        for (String h : List.of(VisualSystemModel.LEGACY_HEADER, VisualSystemModel.THREAD_HEADER, VisualSystemModel.RESOURCE_HEADER)) {
            String link = "L\t" + t + "\t" + q + (h.equals(VisualSystemModel.RESOURCE_HEADER) ? "\tQUEUE_PUT\t0" : "") + "\n";
            var m = VisualSystemModel.parse(h + "\n" + nodes + link);
            assertTrue(m.behavior().states().isEmpty());
            assertTrue(m.behavior().messages().isEmpty());
            assertEquals(1, m.links().size());
            assertTrue(m.serialize().startsWith(VisualSystemModel.HEADER));
        }
    }
    @Test public void limitsAndDuplicateTransitionsAreEnforced() {
        var m = new VisualSystemModel();
        var t = m.add(Kind.THREAD, "T", 0, 0);
        var b = m.behavior();
        var first = b.addState(t.id(), "S");
        b.addTransition(first.id(), first.id(), "Retry");
        assertThrows(IllegalArgumentException.class, () -> b.addTransition(first.id(), first.id(), "Retry"));
        for (int i = 1; i < VisualBehaviorModel.MAX_STATES; i++) b.addState(t.id(), "S" + i);
        assertThrows(IllegalArgumentException.class, () -> b.addState(t.id(), "Overflow"));
        for (int i = 0; i < VisualBehaviorModel.MAX_MESSAGES; i++) b.addMessage(t.id(), t.id(), "Message " + i);
        assertThrows(IllegalArgumentException.class, () -> b.addMessage(t.id(), t.id(), "Overflow"));
        assertEquals(m.serialize(), VisualSystemModel.parse(m.serialize()).serialize());
    }
}
