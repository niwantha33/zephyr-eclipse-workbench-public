// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualResourceSettingsTest {
    @Test public void allResourceKindsRoundTrip() {
        var m = new VisualSystemModel();
        ResourceSettings[] values = {new QueueSettings(16, 32, 4), new MutexSettings(),
                new SemaphoreSettings(0, 3), new EventSettings(0x80000000L), new TimerSettings(1000, 0)};
        for (ResourceSettings value : values) {
            var node = m.add(value.kind(), value.kind().name(), 0, 0);
            m.configureResource(node.id(), value);
        }
        var restored = VisualSystemModel.parse(m.serialize());
        for (var node : m.nodes()) assertEquals(m.resourceSettings(node.id()), restored.resourceSettings(node.id()));
        assertEquals(m.serialize(), restored.serialize());
    }
    @Test public void invalidConfigurationIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new QueueSettings(0, 2, 4));
        assertThrows(IllegalArgumentException.class, () -> new QueueSettings(Integer.MAX_VALUE, 2, 4));
        assertThrows(IllegalArgumentException.class, () -> new QueueSettings(4, 2, 3));
        assertThrows(IllegalArgumentException.class, () -> new SemaphoreSettings(2, 1));
        assertThrows(IllegalArgumentException.class, () -> new SemaphoreSettings(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new SemaphoreSettings(0, 0x100000000L));
        assertThrows(IllegalArgumentException.class, () -> new EventSettings(0x100000000L));
        assertThrows(IllegalArgumentException.class, () -> new TimerSettings(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new TimerSettings(1, -1));
    }
    @Test public void operationsAreTypedAndMultipleOperationsCanShareEndpoints() {
        var m = new VisualSystemModel();
        var t = m.add(Kind.THREAD, "T", 0, 0);
        var q = m.add(Kind.QUEUE, "Q", 10, 10);
        var e = m.add(Kind.EVENT, "E", 10, 20);
        var put = new Link(t.id(), q.id(), Operation.QUEUE_PUT, 0);
        var get = new Link(t.id(), q.id(), Operation.QUEUE_GET, 0);
        var wait = new Link(t.id(), e.id(), Operation.EVENT_WAIT_ALL, 0xffffffffL);
        m.connect(put); m.connect(get); m.connect(wait);
        assertEquals(m.links(), VisualSystemModel.parse(m.serialize()).links());
        assertThrows(IllegalArgumentException.class, () -> m.connect(put));
        assertThrows(IllegalArgumentException.class, () -> m.connect(new Link(q.id(), t.id(), Operation.QUEUE_PUT, 0)));
        assertThrows(IllegalArgumentException.class, () -> m.connect(new Link(t.id(), q.id(), Operation.MUTEX_LOCK, 0)));
        assertThrows(IllegalArgumentException.class, () -> new Link(t.id(), e.id(), Operation.EVENT_POST, 0));
        assertThrows(IllegalArgumentException.class, () -> new Link(t.id(), e.id(), Operation.EVENT_POST, 0x100000000L));
        assertThrows(IllegalArgumentException.class, () -> new Link(t.id(), q.id(), Operation.QUEUE_GET, 1));
        m.disconnect(get);
        assertEquals(java.util.List.of(put, wait), m.links());
        m.remove(e.id());
        assertEquals(java.util.List.of(put), m.links());
    }
    @Test public void legacyVersionsPreserveUnknownResourcesAndGenericEdges() {
        UUID t = UUID.randomUUID(), q = UUID.randomUUID();
        String graph = "N\t" + t + "\tTHREAD\t0\t0\tT\nN\t" + q
                + "\tQUEUE\t1\t1\tQ\nL\t" + t + "\t" + q + "\n";
        for (String header : java.util.List.of(VisualSystemModel.LEGACY_HEADER, VisualSystemModel.THREAD_HEADER)) {
            var m = VisualSystemModel.parse(header + "\n" + graph);
            assertEquals(new Link(t, q), m.links().get(0));
            assertTrue(m.resourceSettings(q).isEmpty());
            assertTrue(m.threadSettings(t).isEmpty());
            assertEquals(m.links(), VisualSystemModel.parse(m.serialize()).links());
        }
        var m = VisualSystemModel.parse(VisualSystemModel.THREAD_HEADER + "\n" + graph
                + "T\t" + t + "\t-1\tPERIODIC\t1000\t1000\t100\t512\n");
        assertEquals(-1, m.threadSettings(t).orElseThrow().priority());
    }
    @Test public void rejectDuplicateWrongKindAndDanglingRecords() {
        var m = new VisualSystemModel();
        var q = m.add(Kind.QUEUE, "Q", 0, 0);
        var t = m.add(Kind.THREAD, "T", 0, 0);
        String original = m.serialize();
        String resource = "R\t" + q.id() + "\tQUEUE\t4\t8\t4\n";
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(original + resource + resource));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(original + resource.replace(q.id().toString(), t.id().toString())));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(original + resource.replace(q.id().toString(), UUID.randomUUID().toString())));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(original + resource.strip() + "\t9\n"));
        assertThrows(IllegalArgumentException.class, () -> m.configureResource(q.id(), new MutexSettings()));
        assertEquals(original, m.serialize());
    }
    @Test public void settingsCanBeClearedAndDeletedWithoutOrphanRecords() {
        var m = new VisualSystemModel();
        var q = m.add(Kind.QUEUE, "Q", 0, 0);
        var settings = new QueueSettings(4, 8, 4);
        m.configureResource(q.id(), settings);
        String snapshot = m.serialize();
        m.clearResourceSettings(q.id());
        assertTrue(m.resourceSettings(q.id()).isEmpty());
        assertEquals(settings, VisualSystemModel.parse(snapshot).resourceSettings(q.id()).orElseThrow());
        m.configureResource(q.id(), settings);
        m.remove(q.id());
        assertFalse(m.serialize().contains(q.id().toString()));
    }
}
