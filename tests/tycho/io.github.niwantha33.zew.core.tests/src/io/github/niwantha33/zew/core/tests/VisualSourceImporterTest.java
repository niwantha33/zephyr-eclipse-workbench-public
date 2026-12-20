// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualSourceImporter;
import io.github.niwantha33.zew.core.VisualSourceImporter.Source;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualSourceImporterTest {
    @Test public void reconstructsStaticObjectsAndDirectCalls() {
        String code = """
                #include <zephyr/kernel.h>
                K_MSGQ_DEFINE(samples, 16, 8, 4);
                K_MUTEX_DEFINE(lock);
                K_SEM_DEFINE(ready, 0U, 3U);
                K_EVENT_DEFINE(flags);
                K_TIMER_DEFINE(timer, NULL, NULL);
                static void worker(void *a, void *b, void *c) {
                    k_msgq_get(&samples, a, K_FOREVER);
                    k_mutex_lock(&lock, K_MSEC(20));
                    k_mutex_unlock(&lock);
                    k_sem_take(&ready, K_FOREVER);
                    k_event_wait_all(&flags, 0x80000000UL, false, K_FOREVER);
                    k_timer_start(&timer, K_MSEC(1), K_NO_WAIT);
                }
                K_THREAD_DEFINE(sensor, 2048, worker, NULL, NULL, NULL, 3, 0, 0);
                """;
        var result = VisualSourceImporter.discover(List.of(new Source("src/main.c", code)));
        var m = result.model();
        assertEquals(6, m.nodes().size());
        assertEquals(6, m.links().size());
        Node thread = node(m, "sensor"), queue = node(m, "samples");
        assertTrue(m.threadSettings(thread.id()).isEmpty());
        assertTrue(m.resourceSettings(node(m, "timer").id()).isEmpty());
        assertEquals(new QueueSettings(16, 8, 4), m.resourceSettings(queue.id()).orElseThrow());
        assertEquals(new SemaphoreSettings(0, 3), m.resourceSettings(node(m, "ready").id()).orElseThrow());
        assertTrue(m.links().contains(new Link(thread.id(), node(m, "flags").id(), Operation.EVENT_WAIT_ALL, 0x80000000L)));
        var evidence = m.sourceEvidence(queue.id()).orElseThrow();
        assertEquals("src/main.c", evidence.path());
        assertEquals(2, evidence.line());
        assertEquals(64, evidence.sha256().length());
        assertTrue(m.sourceEvidence(thread.id()).orElseThrow().observation().contains("priority=3"));
        var restored = VisualSystemModel.parse(m.serialize());
        assertEquals(evidence, restored.sourceEvidence(queue.id()).orElseThrow());
        assertEquals(m.serialize(), restored.serialize());
    }
    private static Node node(VisualSystemModel m, String name) {
        return m.nodes().stream().filter(n -> n.name().equals(name)).findFirst().orElseThrow();
    }
    @Test public void ignoresCommentsStringsAndDirectiveBodies() {
        String source = """
                // K_MUTEX_DEFINE(fake);
                /* K_SEM_DEFINE(fake2, 0, 1); */
                #define MAKE() K_MUTEX_DEFINE(fake3)
                const char *text = "K_MUTEX_DEFINE(fake4)";
                K_MUTEX_DEFINE(real);
                """;
        var result = VisualSourceImporter.discover(List.of(new Source("a.c", source)));
        assertEquals(1, result.model().nodes().size());
        assertEquals("real", result.model().nodes().get(0).name());
    }
    @Test public void ambiguousSymbolsAndComputedValuesRemainUnresolved() {
        var result = VisualSourceImporter.discover(List.of(
                new Source("a.c", "K_MUTEX_DEFINE(duplicate); K_MSGQ_DEFINE(q, sizeof(int), N, 4);"),
                new Source("b.c", "K_MUTEX_DEFINE(duplicate);")));
        assertEquals(1, result.model().nodes().size());
        assertTrue(result.model().resourceSettings(node(result.model(), "q").id()).isEmpty());
        assertTrue(result.observations().stream().anyMatch(s -> s.contains("Ambiguous")));
        assertTrue(result.observations().stream().anyMatch(s -> s.contains("unresolved resource")));
    }
    @Test public void unresolvedEntryAliasesAndDynamicObjectsAreNotInvented() {
        var result = VisualSourceImporter.discover(List.of(new Source("a.c", """
                K_MUTEX_DEFINE(lock);
                K_THREAD_DEFINE(t, 1024, absent, NULL, NULL, NULL, 2, 0, 0);
                static void helper(void) { k_mutex_lock(&lock, K_FOREVER); }
                void main(void) { k_thread_create(x, y, z, a, b, c, d, e, f, g); }
                """)));
        assertEquals(2, result.model().nodes().size());
        assertTrue(result.model().links().isEmpty());
        assertTrue(result.observations().stream().anyMatch(s -> s.contains("Dynamic initialization")));
        assertTrue(result.observations().stream().anyMatch(s -> s.contains("entry body not uniquely resolved")));
    }
    @Test public void deletionAndLegacyMigrationPreserveEvidenceIntegrity() {
        var m = VisualSourceImporter.discover(List.of(new Source("a.h", "K_MUTEX_DEFINE(lock);"))).model();
        Node n = node(m, "lock");
        assertThrows(IllegalArgumentException.class, () -> m.recordSourceEvidence(n.id(), m.sourceEvidence(n.id()).orElseThrow()));
        assertThrows(IllegalArgumentException.class, () -> new SourceEvidence("a.c", 0, "invalid", "bad"));
        m.remove(n.id());
        assertFalse(m.serialize().contains("P\t"));
        var legacy = VisualSystemModel.parse(VisualSystemModel.BEHAVIOR_HEADER + "\n");
        assertTrue(legacy.nodes().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> VisualSourceImporter.discover(List.of(
                new Source("a.c", ""), new Source("a.c", ""))));
    }
}
