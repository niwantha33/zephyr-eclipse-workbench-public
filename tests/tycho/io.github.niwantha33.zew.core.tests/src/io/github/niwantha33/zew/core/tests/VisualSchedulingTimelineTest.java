// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualSchedulingTimeline;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualSchedulingTimelineTest {
    private static void add(VisualSystemModel m, String name, int p, long c, long t, long d) {
        Node node = m.add(Kind.THREAD, name, 0, 0);
        m.configureThread(node.id(), new ThreadSettings(p, Activation.PERIODIC, t, d, c, 512));
    }
    @Test public void showsPreemptionResumeAndIdle() {
        var m = new VisualSystemModel();
        add(m, "A", 0, 2, 5, 5);
        add(m, "B", 1, 5, 20, 20);
        var r = VisualSchedulingTimeline.simulate(m, 10);
        var names = r.slices().stream().map(s -> s.lane() < 0 ? "idle" : r.lanes().get(s.lane()).name()).toList();
        assertEquals(java.util.List.of("A", "B", "A", "B", "idle"), names);
        assertEquals(java.util.List.of(0L, 2L, 5L, 7L, 9L), r.slices().stream().map(s -> s.startUs()).toList());
        assertEquals(java.util.List.of(2L, 5L, 7L, 9L, 10L), r.slices().stream().map(s -> s.endUs()).toList());
        assertFalse(r.jobs().stream().anyMatch(j -> j.missed()));
    }
    @Test public void deadlineAtHorizonAndUnfinishedJobAreDistinguished() {
        var m = new VisualSystemModel();
        add(m, "A", 0, 5, 10, 5);
        add(m, "B", 1, 3, 10, 5);
        add(m, "C", 2, 1, 10, 6);
        var r = VisualSchedulingTimeline.simulate(m, 5);
        var a = r.jobs().stream().filter(j -> r.lanes().get(j.lane()).name().equals("A")).findFirst().orElseThrow();
        var b = r.jobs().stream().filter(j -> r.lanes().get(j.lane()).name().equals("B")).findFirst().orElseThrow();
        var c = r.jobs().stream().filter(j -> r.lanes().get(j.lane()).name().equals("C")).findFirst().orElseThrow();
        assertEquals(Long.valueOf(5), a.completionUs());
        assertFalse(a.missed());
        assertTrue(b.missed());
        assertNull(b.completionUs());
        assertFalse(c.missed());
    }
    @Test public void retainsLateJobsAndRejectsUnsupportedWorkload() {
        var m = new VisualSystemModel();
        add(m, "A", 0, 6, 5, 5);
        var r = VisualSchedulingTimeline.simulate(m, 12);
        assertEquals(2L, r.jobs().stream().filter(j -> j.missed()).count());
        assertEquals(Long.valueOf(6), r.jobs().get(0).completionUs());
        assertEquals(Long.valueOf(12), r.jobs().get(1).completionUs());
        assertThrows(IllegalArgumentException.class, () -> VisualSchedulingTimeline.simulate(m, 0));
        assertThrows(IllegalArgumentException.class, () -> VisualSchedulingTimeline.simulate(m, 100000));
        add(m, "B", 0, 1, 5, 5);
        assertThrows(IllegalArgumentException.class, () -> VisualSchedulingTimeline.simulate(m, 10));
    }
}
