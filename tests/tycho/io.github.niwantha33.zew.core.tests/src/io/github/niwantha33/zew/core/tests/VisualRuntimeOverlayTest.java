// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualRuntimeOverlay;
import io.github.niwantha33.zew.core.VisualRuntimeOverlay.Row;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.Kind;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualRuntimeOverlayTest {
    private static Row row(String name, long ns, String pct) {
        return new Row(name, ns, new BigDecimal(pct));
    }
    @Test public void onlyExplicitMappingProducesObservation() {
        var m = new VisualSystemModel();
        var a = m.add(Kind.THREAD, "sensor", 0, 0);
        var b = m.add(Kind.THREAD, "DSP", 0, 0);
        Row observed = row("sensor", 5000, "25");
        assertTrue(VisualRuntimeOverlay.project(m, Map.of(), List.of(observed)).isEmpty());
        var actual = VisualRuntimeOverlay.project(m, Map.of(b.id(), "sensor"), List.of(observed));
        assertEquals(Map.of(b.id(), observed), actual);
        assertFalse(actual.containsKey(a.id()));
        assertThrows(UnsupportedOperationException.class, () -> actual.clear());
    }
    @Test public void ambiguousMissingAndBlankNamesAreNotMapped() {
        var m = new VisualSystemModel();
        var a = m.add(Kind.THREAD, "A", 0, 0);
        var b = m.add(Kind.THREAD, "B", 0, 0);
        var rows = List.of(row("dup", 1, "1"), row("dup", 2, "2"), row("", 1, "1"), row("unique", 3, "3"));
        assertEquals(List.of("unique"), VisualRuntimeOverlay.eligibleNames(rows));
        assertTrue(VisualRuntimeOverlay.project(m, Map.of(a.id(), "dup", b.id(), "missing"), rows).isEmpty());
        assertTrue(VisualRuntimeOverlay.project(m, Map.of(a.id(), "unique", b.id(), "unique"), rows).isEmpty());
    }
    @Test public void ignoresResourcesAndDeletedNodes() {
        var m = new VisualSystemModel();
        var a = m.add(Kind.THREAD, "A", 0, 0);
        var q = m.add(Kind.QUEUE, "Q", 0, 0);
        var rows = List.of(row("a", 1, "10"), row("q", 1, "10"));
        var mapping = Map.of(a.id(), "a", q.id(), "q");
        assertEquals(1, VisualRuntimeOverlay.project(m, mapping, rows).size());
        m.remove(a.id());
        assertTrue(VisualRuntimeOverlay.project(m, mapping, rows).isEmpty());
    }
    @Test public void preservesZeroAndReplacesRatherThanAccumulatesWindows() {
        var m = new VisualSystemModel();
        var a = m.add(Kind.THREAD, "A", 0, 0);
        var mapping = Map.of(a.id(), "a");
        assertEquals(row("a", 0, "0"), VisualRuntimeOverlay.project(m, mapping, List.of(row("a", 0, "0"))).get(a.id()));
        assertEquals(row("a", 100, "100"), VisualRuntimeOverlay.project(m, mapping, List.of(row("a", 100, "100"))).get(a.id()));
        assertTrue(VisualRuntimeOverlay.project(m, mapping, List.of()).isEmpty());
    }
    @Test public void elapsedBudgetComparisonDoesNotClaimCpuWcet() {
        var within = VisualRuntimeOverlay.cycleTiming(1000, 3000, 2);
        assertEquals(2000L, within.elapsedNs());
        assertEquals("Elapsed within budget", within.budgetAssessment());
        assertEquals("Elapsed above budget; CPU WCET unknown",
                VisualRuntimeOverlay.cycleTiming(1000, 3001, 2).budgetAssessment());
        assertEquals("WCET unspecified", VisualRuntimeOverlay.cycleTiming(0, 1, 0).budgetAssessment());
        assertEquals("Elapsed within budget",
                VisualRuntimeOverlay.cycleTiming(0, Long.MAX_VALUE, Long.MAX_VALUE).budgetAssessment());
        assertThrows(IllegalArgumentException.class, () -> VisualRuntimeOverlay.cycleTiming(2, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> VisualRuntimeOverlay.cycleTiming(-1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> VisualRuntimeOverlay.cycleTiming(0, 1, -1));
    }
    @Test public void invalidCpuEvidenceIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> row("a", -1, "0"));
        assertThrows(IllegalArgumentException.class, () -> row("a", 0, "-1"));
        assertThrows(IllegalArgumentException.class, () -> row("a", 0, "100.01"));
    }
}
