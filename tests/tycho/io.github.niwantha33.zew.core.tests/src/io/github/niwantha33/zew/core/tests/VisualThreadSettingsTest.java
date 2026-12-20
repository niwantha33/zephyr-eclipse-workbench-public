// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.Activation;
import io.github.niwantha33.zew.core.VisualSystemModel.Kind;
import io.github.niwantha33.zew.core.VisualSystemModel.ThreadSettings;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualThreadSettingsTest {
    private static ThreadSettings periodic() {
        return new ThreadSettings(-2, Activation.PERIODIC, 10000, 8000, 1500, 2048);
    }
    @Test public void legacyMigrationPreservesGraphWithoutInventingTiming() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        String legacy = "ZEW-SYSTEM\t1\nN\t" + a + "\tTHREAD\t20\t40\tADC\nN\t"
                + b + "\tQUEUE\t280\t40\tQueue\nL\t" + a + "\t" + b + "\n";
        var model = VisualSystemModel.parse(legacy);
        assertEquals(2, model.nodes().size());
        assertEquals(1, model.links().size());
        assertTrue(model.threadSettings(a).isEmpty());
        assertTrue(model.serialize().startsWith(VisualSystemModel.HEADER + "\n"));
        assertEquals(model.nodes(), VisualSystemModel.parse(model.serialize()).nodes());
    }
    @Test public void roundTripRetainsAllActivationModesAndSignedPriority() {
        var model = new VisualSystemModel();
        var a = model.add(Kind.THREAD, "ADC", 0, 0);
        var b = model.add(Kind.THREAD, "CAN", 0, 100);
        var c = model.add(Kind.THREAD, "Logger", 0, 200);
        var sporadic = new ThreadSettings(2, Activation.SPORADIC, 500, 1000, 200, 1024);
        var aperiodic = new ThreadSettings(0, Activation.APERIODIC, 0, 0, 0, 4096);
        model.configureThread(a.id(), periodic());
        model.configureThread(b.id(), sporadic);
        model.configureThread(c.id(), aperiodic);
        model.move(a.id(), 20, 30);
        model.rename(a.id(), "Sensor");
        var restored = VisualSystemModel.parse(model.serialize());
        assertEquals(periodic(), restored.threadSettings(a.id()).orElseThrow());
        assertEquals(sporadic, restored.threadSettings(b.id()).orElseThrow());
        assertEquals(aperiodic, restored.threadSettings(c.id()).orElseThrow());
        assertEquals(model.serialize(), restored.serialize());
    }
    @Test public void clearingAndDeletingRemoveOnlyAssociatedSettings() {
        var m = new VisualSystemModel();
        var a = m.add(Kind.THREAD, "A", 0, 0);
        var b = m.add(Kind.THREAD, "B", 0, 100);
        m.configureThread(a.id(), periodic());
        m.configureThread(b.id(), periodic());
        String before = m.serialize();
        m.clearThreadSettings(a.id());
        assertTrue(m.threadSettings(a.id()).isEmpty());
        assertEquals(periodic(), VisualSystemModel.parse(before).threadSettings(a.id()).orElseThrow());
        m.remove(b.id());
        assertFalse(m.serialize().contains(b.id().toString()));
        assertThrows(IllegalArgumentException.class, () -> m.threadSettings(b.id()));
    }
    @Test public void validationDistinguishesInvalidValuesFromInfeasibleDesigns() {
        assertThrows(IllegalArgumentException.class, () -> new ThreadSettings(0, Activation.PERIODIC, 0, 0, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new ThreadSettings(0, Activation.APERIODIC, 1, 0, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new ThreadSettings(0, Activation.SPORADIC, 1, -1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new ThreadSettings(0, Activation.PERIODIC, 1, 1, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> new ThreadSettings(0, Activation.PERIODIC, 1, 1, 1, 0));
        assertEquals(2, new ThreadSettings(0, Activation.PERIODIC, 1, 1, 2, 1).warnings().size());
        assertEquals(2, new ThreadSettings(0, Activation.APERIODIC, 0, 0, 0, 1).warnings().size());
        assertTrue(periodic().warnings().isEmpty());
    }
    @Test public void rejectsSettingsForNonThreadsAndDanglingOrDuplicateRecords() {
        var m = new VisualSystemModel();
        var q = m.add(Kind.QUEUE, "Q", 0, 0);
        var t = m.add(Kind.THREAD, "T", 0, 100);
        String before = m.serialize();
        assertThrows(IllegalArgumentException.class, () -> m.configureThread(q.id(), periodic()));
        assertEquals(before, m.serialize());
        String settings = "T\t" + t.id() + "\t-2\tPERIODIC\t10000\t8000\t1500\t2048\n";
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(before + settings + settings));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(before + settings.replace(t.id().toString(), q.id().toString())));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(before + settings.replace(t.id().toString(), UUID.randomUUID().toString())));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemModel.parse(before.replace(VisualSystemModel.HEADER, VisualSystemModel.LEGACY_HEADER) + settings));
    }
}
