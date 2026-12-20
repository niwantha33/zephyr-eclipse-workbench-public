// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.Kind;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualSystemModelTest {
    @Test public void roundTripPreservesIdentityLayoutAndConnections() {
        var model = new VisualSystemModel();
        var a = model.add(Kind.THREAD, "Sensor acquisition", 20, 40);
        var b = model.add(Kind.QUEUE, "測定 queue", 280, 90);
        model.connect(a.id(), b.id());
        model.move(a.id(), 120, 160);
        model.rename(a.id(), "ADC thread");
        var copy = VisualSystemModel.parse(model.serialize());
        assertEquals(model.nodes(), copy.nodes());
        assertEquals(model.links(), copy.links());
        assertEquals(model.serialize(), copy.serialize());
        assertEquals(copy.serialize(), VisualSystemModel.parse(copy.serialize().replace("\n", "\r\n")).serialize());
    }
    @Test public void deletionRemovesIncidentLinksOnly() {
        var model = new VisualSystemModel();
        var a = model.add(Kind.THREAD, "A", 0, 0);
        var b = model.add(Kind.MUTEX, "B", 1, 1);
        var c = model.add(Kind.THREAD, "C", 2, 2);
        model.connect(a.id(), b.id());
        model.connect(b.id(), c.id());
        model.connect(c.id(), a.id());
        model.remove(b.id());
        assertEquals(2, model.nodes().size());
        assertEquals(1, model.links().size());
        assertEquals(c.id(), model.links().get(0).source());
        model.disconnect(c.id(), a.id());
        assertTrue(model.links().isEmpty());
    }
    @Test public void invalidOperationsAreRejectedWithoutChangingModel() {
        var model = new VisualSystemModel();
        var a = model.add(Kind.THREAD, "A", 0, 0);
        var b = model.add(Kind.QUEUE, "B", 1, 1);
        model.connect(a.id(), b.id());
        String before = model.serialize();
        assertThrows(IllegalArgumentException.class, () -> model.connect(a.id(), b.id()));
        assertThrows(IllegalArgumentException.class, () -> model.connect(a.id(), a.id()));
        assertThrows(IllegalArgumentException.class, () -> model.move(a.id(), -1, 0));
        assertThrows(IllegalArgumentException.class, () -> model.rename(a.id(), "bad\tname"));
        assertThrows(IllegalArgumentException.class, () -> model.remove(java.util.UUID.randomUUID()));
        assertEquals(before, model.serialize());
    }
    @Test public void invalidFilesAreNotSilentlyRepaired() {
        String header = VisualSystemModel.HEADER + "\n";
        String id = java.util.UUID.randomUUID().toString();
        String node = "N\t" + id + "\tTHREAD\t0\t0\tA\n";
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse("ZEW-SYSTEM\t6\n"));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(header + node + node));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(header + node
                + "L\t" + id + "\t" + java.util.UUID.randomUUID() + "\tGENERIC\t0\n"));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(header + "bad record\n"));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse("x".repeat(VisualSystemModel.MAX_TEXT + 1)));
    }
    @Test public void maximumNodeCountIsEnforced() {
        var model = new VisualSystemModel();
        for (int i = 0; i < VisualSystemModel.MAX_NODES; i++) model.add(Kind.COMPONENT, "n" + i, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> model.add(Kind.THREAD, "extra", 0, 0));
        assertEquals(VisualSystemModel.MAX_NODES, VisualSystemModel.parse(model.serialize()).nodes().size());
    }
}
