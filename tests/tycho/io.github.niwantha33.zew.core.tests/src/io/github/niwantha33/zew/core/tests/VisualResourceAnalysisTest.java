// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualResourceAnalysis;
import io.github.niwantha33.zew.core.VisualResourceAnalysis.Code;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualResourceAnalysisTest {
    private static Node thread(VisualSystemModel m, String name, int priority) {
        Node t = m.add(Kind.THREAD, name, 0, 0);
        m.configureThread(t.id(), new ThreadSettings(priority, Activation.PERIODIC, 100, 100, 10, 512));
        return t;
    }
    private static Node resource(VisualSystemModel m, ResourceSettings settings) {
        Node n = m.add(settings.kind(), settings.kind().name(), 0, 0);
        m.configureResource(n.id(), settings);
        return n;
    }
    private static void use(VisualSystemModel m, Node t, Node r, Operation op) {
        m.connect(new Link(t.id(), r.id(), op, 0));
    }
    private static void lockPair(VisualSystemModel m, Node t, Node mutex) {
        use(m, t, mutex, Operation.MUTEX_LOCK);
        use(m, t, mutex, Operation.MUTEX_UNLOCK);
    }
    private static List<VisualResourceAnalysis.Finding> findings(VisualSystemModel m, Code code) {
        return VisualResourceAnalysis.analyze(m).findings().stream().filter(f -> f.code() == code).toList();
    }
    @Test public void sharedSingleMutexIsNotACycle() {
        var m = new VisualSystemModel();
        Node a = thread(m, "A", 1), b = thread(m, "B", 3);
        Node mutex = resource(m, new MutexSettings());
        lockPair(m, a, mutex); lockPair(m, b, mutex);
        assertTrue(findings(m, Code.MUTEX_CYCLE).isEmpty());
        assertEquals(1, findings(m, Code.PRIORITY_CONTENTION).size());
        assertTrue(findings(m, Code.PRIORITY_INVERSION_EXPOSURE).isEmpty());
        Node middle = thread(m, "Middle", 2);
        assertTrue(findings(m, Code.PRIORITY_INVERSION_EXPOSURE).get(0).nodes().contains(middle.id()));
    }
    @Test public void twoMutexCircularWaitTopologyHasValidWitness() {
        var m = new VisualSystemModel();
        Node a = thread(m, "A", 1), b = thread(m, "B", 2);
        Node x = resource(m, new MutexSettings()), y = resource(m, new MutexSettings());
        lockPair(m, a, x); lockPair(m, a, y); lockPair(m, b, x); lockPair(m, b, y);
        var cycles = findings(m, Code.MUTEX_CYCLE);
        assertEquals(1, cycles.size());
        var witness = cycles.get(0).nodes();
        assertEquals(4, witness.size());
        assertEquals(4, witness.stream().distinct().count());
        for (int i = 0; i < witness.size(); i++) {
            var from = witness.get(i);
            var to = witness.get((i + 1) % witness.size());
            assertTrue(m.links().stream().anyMatch(l -> l.operation() == Operation.MUTEX_LOCK
                    && ((l.source().equals(from) && l.target().equals(to))
                    || (l.source().equals(to) && l.target().equals(from)))));
        }
        m.disconnect(new Link(b.id(), y.id(), Operation.MUTEX_LOCK, 0));
        assertTrue(findings(m, Code.MUTEX_CYCLE).isEmpty());
    }
    @Test public void detectsLongerCycleButNotAChain() {
        var m = new VisualSystemModel();
        Node a = thread(m, "A", 0), b = thread(m, "B", 1), c = thread(m, "C", 2);
        Node x = resource(m, new MutexSettings()), y = resource(m, new MutexSettings()),
                z = resource(m, new MutexSettings());
        lockPair(m, a, x); lockPair(m, b, x); lockPair(m, b, y);
        lockPair(m, c, y); lockPair(m, c, z);
        assertTrue(findings(m, Code.MUTEX_CYCLE).isEmpty());
        lockPair(m, a, z);
        assertEquals(6, findings(m, Code.MUTEX_CYCLE).get(0).nodes().size());
    }
    @Test public void unmatchedMutexOperationsAreModelWarnings() {
        var m = new VisualSystemModel();
        Node a = thread(m, "A", 1), b = thread(m, "B", 2);
        Node mutex = resource(m, new MutexSettings());
        use(m, a, mutex, Operation.MUTEX_LOCK); use(m, b, mutex, Operation.MUTEX_UNLOCK);
        assertEquals(1, findings(m, Code.LOCK_WITHOUT_UNLOCK).size());
        assertEquals(1, findings(m, Code.UNLOCK_WITHOUT_LOCK).size());
        assertTrue(findings(m, Code.PRIORITY_CONTENTION).isEmpty());
    }
    @Test public void checksQueueAndSemaphoreSupply() {
        var m = new VisualSystemModel();
        Node t = thread(m, "T", 1);
        Node q = resource(m, new QueueSettings(4, 8, 4));
        Node s = resource(m, new SemaphoreSettings(0, 1));
        use(m, t, q, Operation.QUEUE_GET); use(m, t, s, Operation.SEM_TAKE);
        assertEquals(1, findings(m, Code.QUEUE_NO_PRODUCER).size());
        assertEquals(1, findings(m, Code.SEMAPHORE_NO_GIVER).size());
        use(m, t, q, Operation.QUEUE_PUT); use(m, t, s, Operation.SEM_GIVE);
        assertTrue(findings(m, Code.QUEUE_NO_PRODUCER).isEmpty());
        assertTrue(findings(m, Code.SEMAPHORE_NO_GIVER).isEmpty());
        m.disconnect(new Link(t.id(), q.id(), Operation.QUEUE_GET, 0));
        assertEquals(1, findings(m, Code.QUEUE_NO_CONSUMER).size());
    }
    @Test public void distinguishesEventAnyAllAndClearOverlap() {
        var m = new VisualSystemModel();
        Node t = thread(m, "T", 1);
        Node e = resource(m, new EventSettings(1));
        m.connect(new Link(t.id(), e.id(), Operation.EVENT_WAIT_ANY, 3));
        m.connect(new Link(t.id(), e.id(), Operation.EVENT_WAIT_ALL, 3));
        assertEquals(1, findings(m, Code.EVENT_UNSATISFIED_MASK).size());
        m.connect(new Link(t.id(), e.id(), Operation.EVENT_POST, 2));
        assertTrue(findings(m, Code.EVENT_UNSATISFIED_MASK).isEmpty());
        m.connect(new Link(t.id(), e.id(), Operation.EVENT_CLEAR, 2));
        assertEquals(2, findings(m, Code.EVENT_CLEAR_OVERLAP).size());
    }
    @Test public void timerOwnershipAndMissingStart() {
        var m = new VisualSystemModel();
        Node a = thread(m, "A", 1), b = thread(m, "B", 2);
        Node timer = resource(m, new TimerSettings(100, 0));
        use(m, a, timer, Operation.TIMER_STATUS_SYNC);
        assertEquals(1, findings(m, Code.TIMER_NO_START).size());
        use(m, a, timer, Operation.TIMER_START); use(m, b, timer, Operation.TIMER_START);
        assertTrue(findings(m, Code.TIMER_NO_START).isEmpty());
        assertEquals(1, findings(m, Code.TIMER_MULTIPLE_STARTERS).size());
    }
    @Test public void incompleteGenericAndEmptyModelsAreNotSafetyProof() {
        var m = new VisualSystemModel();
        var empty = VisualResourceAnalysis.analyze(m);
        assertTrue(empty.findings().isEmpty());
        assertTrue(empty.limitations().stream().anyMatch(s -> s.contains("does not establish safety")));
        Node t = m.add(Kind.THREAD, "Unknown", 0, 0);
        Node e = m.add(Kind.EVENT, "Unknown event", 0, 0);
        m.connect(t.id(), e.id());
        m.connect(new Link(t.id(), e.id(), Operation.EVENT_WAIT_ALL, 1));
        assertEquals(2, findings(m, Code.MISSING_SETTINGS).size());
        assertEquals(1, findings(m, Code.GENERIC_LINKS).size());
        assertTrue(findings(m, Code.EVENT_UNSATISFIED_MASK).isEmpty());
    }
}
