// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualSchedulingAnalysis;
import io.github.niwantha33.zew.core.VisualSchedulingAnalysis.*;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualSchedulingAnalysisTest {
    private static Node add(VisualSystemModel m, String name, int p, Activation mode, long c, long t, long d) {
        Node node = m.add(Kind.THREAD, name, 0, 0);
        m.configureThread(node.id(), new ThreadSettings(p, mode, t, d, c, 1024));
        return node;
    }
    private static void periodic(VisualSystemModel m, String name, int p, long c, long t) {
        add(m, name, p, Activation.PERIODIC, c, t, t);
    }
    @Test public void knownThreeTaskSet() {
        var m = new VisualSystemModel();
        periodic(m, "C", 3, 2800, 20000);
        periodic(m, "A", 1, 1000, 5000);
        periodic(m, "B", 2, 2000, 10000);
        Report r = VisualSchedulingAnalysis.analyze(m);
        assertTrue(r.completeUtilization());
        assertEquals(0.54, r.knownUtilization(), 1e-12);
        assertEquals(0.7797631496846196, r.rmsBound(), 1e-12);
        assertEquals(Rms.PASS, r.rms());
        assertEquals(java.util.List.of(1000L, 3000L, 6800L), r.tasks().stream().map(Task::responseUs).toList());
        assertTrue(r.tasks().stream().allMatch(t -> t.verdict() == Verdict.MEETS_BASELINE));
    }
    @Test public void exceedingRmsBoundDoesNotProveFailure() {
        var m = new VisualSystemModel();
        periodic(m, "A", 0, 2, 5);
        periodic(m, "B", 1, 5, 10);
        Report r = VisualSchedulingAnalysis.analyze(m);
        assertEquals(Rms.ABOVE_BOUND, r.rms());
        assertEquals(Long.valueOf(9), r.tasks().get(1).responseUs());
        assertEquals(Verdict.MEETS_BASELINE, r.tasks().get(1).verdict());
    }
    @Test public void detectsOverloadAndDeadlineFailure() {
        var m = new VisualSystemModel();
        periodic(m, "A", 0, 4, 5);
        periodic(m, "B", 1, 4, 10);
        Report r = VisualSchedulingAnalysis.analyze(m);
        assertTrue(r.overload());
        assertEquals(Verdict.EXCEEDS_DEADLINE, r.tasks().get(1).verdict());
        assertNull(r.tasks().get(1).responseUs());
    }
    @Test public void sporadicConstrainedDeadlineUsesActualPriorityNotRms() {
        var m = new VisualSystemModel();
        add(m, "A", 0, Activation.SPORADIC, 2, 10, 6);
        add(m, "B", 1, Activation.PERIODIC, 1, 4, 3);
        Report r = VisualSchedulingAnalysis.analyze(m);
        assertEquals(Rms.NOT_APPLICABLE, r.rms());
        assertEquals(Long.valueOf(3), r.tasks().get(1).responseUs());
    }
    @Test public void unsupportedAndMissingInputsNeverPassResponseAnalysis() {
        var m = new VisualSystemModel();
        periodic(m, "A", 0, 1, 10);
        var missing = m.add(Kind.THREAD, "Unknown", 0, 0);
        Report r = VisualSchedulingAnalysis.analyze(m);
        assertFalse(r.completeUtilization());
        assertEquals(0.1, r.knownUtilization(), 1e-12);
        assertTrue(r.tasks().stream().allMatch(t -> t.verdict() == Verdict.NOT_ANALYZED));
        for (ThreadSettings unsupported : java.util.List.of(
                new ThreadSettings(0, Activation.PERIODIC, 5, 5, 1, 512),
                new ThreadSettings(-1, Activation.PERIODIC, 5, 5, 1, 512),
                new ThreadSettings(1, Activation.PERIODIC, 5, 6, 1, 512),
                new ThreadSettings(1, Activation.APERIODIC, 0, 5, 1, 512))) {
            m.configureThread(missing.id(), unsupported);
            r = VisualSchedulingAnalysis.analyze(m);
            assertEquals(Rms.NOT_APPLICABLE, r.rms());
            assertTrue(r.tasks().stream().allMatch(t -> t.verdict() == Verdict.NOT_ANALYZED));
        }
    }
    @Test public void exactCapacityAndOverflowSafeRecurrence() {
        var m = new VisualSystemModel();
        periodic(m, "A", 0, Long.MAX_VALUE, Long.MAX_VALUE);
        Report r = VisualSchedulingAnalysis.analyze(m);
        assertFalse(r.overload());
        assertEquals(Rms.PASS, r.rms());
        assertEquals(Long.valueOf(Long.MAX_VALUE), r.tasks().get(0).responseUs());
        periodic(m, "B", 1, 1, Long.MAX_VALUE);
        r = VisualSchedulingAnalysis.analyze(m);
        assertTrue(r.overload()); // double rounds to 1; rational comparison does not.
        assertEquals(Verdict.EXCEEDS_DEADLINE, r.tasks().get(1).verdict());
    }
    @Test public void resourceRelationshipsAreExplicitlyExcludedFromBaseline() {
        var m = new VisualSystemModel();
        Node t = add(m, "T", 0, Activation.PERIODIC, 1, 10, 10);
        Node mutex = m.add(Kind.MUTEX, "M", 0, 0);
        m.connect(new Link(t.id(), mutex.id(), Operation.MUTEX_LOCK, 0));
        Report r = VisualSchedulingAnalysis.analyze(m);
        assertEquals(Verdict.MEETS_BASELINE, r.tasks().get(0).verdict());
        assertTrue(r.limitations().stream().anyMatch(s -> s.contains("blocking")));
        assertTrue(r.limitations().stream().anyMatch(s -> s.contains("Graph relationships")));
    }
    @Test public void extendedBoundsIncludeOwnJitterHigherPriorityWorkBlockingAndIsr() {
        var m = new VisualSystemModel();
        periodic(m, "A", 0, 2, 10);
        periodic(m, "B", 1, 3, 20);
        Report r = VisualSchedulingAnalysis.analyze(m, new Interference(1, 1, 1, 5));
        assertEquals(Rms.NOT_APPLICABLE, r.rms());
        assertEquals(0.55, r.knownUtilization(), 1e-12);
        assertEquals(Long.valueOf(5), r.tasks().get(0).responseUs());
        assertEquals(Long.valueOf(9), r.tasks().get(1).responseUs());
    }
    @Test public void extendedBoundsDetectDeadlineRiskAndRejectInvalidInput() {
        var m = new VisualSystemModel();
        add(m, "T", 0, Activation.PERIODIC, 3, 10, 5);
        assertEquals(Verdict.MEETS_BASELINE, VisualSchedulingAnalysis.analyze(m).tasks().get(0).verdict());
        var r = VisualSchedulingAnalysis.analyze(m, new Interference(1, 2, 0, 0));
        assertEquals(Verdict.EXCEEDS_DEADLINE, r.tasks().get(0).verdict());
        assertNull(r.tasks().get(0).responseUs());
        assertThrows(IllegalArgumentException.class, () -> new Interference(-1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Interference(0, 0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new Interference(0, 0, 6, 5));
    }
    @Test public void extendedBoundsAvoidOverflow() {
        var m = new VisualSystemModel();
        periodic(m, "A", 0, Long.MAX_VALUE, Long.MAX_VALUE);
        var r = VisualSchedulingAnalysis.analyze(m, new Interference(1, 0, 0, 0));
        assertEquals(Verdict.EXCEEDS_DEADLINE, r.tasks().get(0).verdict());
    }
    @Test public void emptySetIsNotQualified() {
        Report r = VisualSchedulingAnalysis.analyze(new VisualSystemModel());
        assertFalse(r.completeUtilization());
        assertEquals(Rms.NOT_APPLICABLE, r.rms());
        assertTrue(r.tasks().isEmpty());
    }
}
