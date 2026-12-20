// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualSystemGenerator;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualSystemGeneratorTest {
    private static Node thread(VisualSystemModel model, int priority) {
        Node node = model.add(Kind.THREAD, "Sensor thread", 0, 0);
        model.configureThread(node.id(), new ThreadSettings(priority, Activation.PERIODIC,
                10000, 10000, 1000, 2048));
        return node;
    }
    @Test public void generatesAllKernelObjectsAndTypedOperations() {
        var model = new VisualSystemModel();
        Node t = thread(model, -20);
        ResourceSettings[] values = {new QueueSettings(16, 32, 4), new MutexSettings(),
                new SemaphoreSettings(0, 3), new EventSettings(0x80000000L), new TimerSettings(1000, 0)};
        for (ResourceSettings value : values) {
            Node r = model.add(value.kind(), value.kind().name(), 0, 0);
            model.configureResource(r.id(), value);
            for (Operation op : Operation.values())
                if (op != Operation.GENERIC && op.supports(Kind.THREAD, r.kind()))
                    model.connect(new Link(t.id(), r.id(), op, op.needsMask() ? 0xffffffffL : 0));
        }
        var result = VisualSystemGenerator.generate(model);
        String c = result.files().get("zew_system.c");
        String h = result.files().get("zew_system.h");
        for (String macro : new String[] {"K_MSGQ_DEFINE", "K_MUTEX_DEFINE", "K_SEM_DEFINE",
                "K_EVENT_DEFINE", "K_TIMER_DEFINE", "K_THREAD_STACK_DEFINE", "K_THREAD_STACK_SIZEOF"})
            assertTrue(macro, c.contains(macro + "("));
        for (String api : new String[] {"k_msgq_put", "k_msgq_get", "k_mutex_lock", "k_mutex_unlock",
                "k_sem_take", "k_sem_give", "k_event_post", "k_event_wait", "k_event_wait_all",
                "k_event_clear", "k_timer_start", "k_timer_stop", "k_timer_status_sync", "k_thread_create"})
            assertTrue(api, c.contains(api + "("));
        assertTrue(c.contains("UINT32_C(0x80000000)"));
        assertTrue(c.contains("UINT32_C(0xffffffff)"));
        assertTrue(c.contains("K_USEC(1000LL), K_NO_WAIT"));
        assertTrue(c.contains("atomic_cas"));
        assertTrue(h.contains("bool reset, k_timeout_t timeout"));
        assertTrue(result.files().get("prj.conf").contains("CONFIG_NUM_COOP_PRIORITIES=20\n"));
        assertTrue(result.files().get("prj.conf").contains("CONFIG_EVENTS=y"));
        assertTrue(result.files().get("CMakeLists.txt").contains("main.c zew_system.c"));
        assertFalse(result.files().get("main.c").contains("zew_start_"));
        assertFalse(result.files().get("main.c").contains("k_timer_start"));
    }
    @Test public void blocksIncompleteDesignAndUnsupportedTargetRanges() {
        var model = new VisualSystemModel();
        assertThrows(IllegalArgumentException.class, () -> VisualSystemGenerator.generate(model));
        Node t = model.add(Kind.THREAD, "T", 0, 0);
        Node q = model.add(Kind.QUEUE, "Q", 0, 0);
        var failure = assertThrows(IllegalArgumentException.class, () -> VisualSystemGenerator.generate(model));
        assertTrue(failure.getMessage().contains("T: thread settings missing"));
        assertTrue(failure.getMessage().contains("Q: resource settings missing"));
        model.configureResource(q.id(), new QueueSettings(4, 1, 4));
        model.configureThread(t.id(), new ThreadSettings(127, Activation.APERIODIC, 0, 0, 0, 512));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemGenerator.generate(model));
        model.configureThread(t.id(), new ThreadSettings(126, Activation.APERIODIC, 0, 0, 0, 512));
        assertTrue(VisualSystemGenerator.generate(model).files().get("prj.conf")
                .contains("CONFIG_NUM_PREEMPT_PRIORITIES=127\n"));
        Node timer = model.add(Kind.TIMER, "Timer", 0, 0);
        model.configureResource(timer.id(), new TimerSettings((long) Integer.MAX_VALUE + 1, 0));
        assertThrows(IllegalArgumentException.class, () -> VisualSystemGenerator.generate(model));
    }
    @Test public void deterministicOutputAndStableSymbolsDoNotUseUntrustedDisplayNames() {
        var model = new VisualSystemModel();
        Node t = thread(model, 2);
        Node q = model.add(Kind.QUEUE, "queue */ #include \"evil.h\"", 0, 0);
        model.configureResource(q.id(), new QueueSettings(4, 8, 4));
        model.connect(new Link(t.id(), q.id(), Operation.QUEUE_GET, 0));
        var first = VisualSystemGenerator.generate(model);
        assertEquals(first, VisualSystemGenerator.generate(VisualSystemModel.parse(model.serialize())));
        for (String name : new String[] {"zew_system.c", "zew_system.h", "main.c", "prj.conf", "CMakeLists.txt"})
            assertFalse(first.files().get(name).contains("evil.h"));
        assertTrue(first.files().get("GENERATION.txt").contains("evil.h"));
        model.rename(q.id(), "Renamed");
        model.move(q.id(), 50, 100);
        var second = VisualSystemGenerator.generate(model);
        assertEquals(first.files().get("zew_system.c"), second.files().get("zew_system.c"));
        assertEquals(first.files().get("zew_system.h"), second.files().get("zew_system.h"));
        assertThrows(UnsupportedOperationException.class, () -> first.files().put("main.c", "changed"));
    }
    @Test public void readableAliasesAndUserSourceKeepStableIdentity() {
        var model = new VisualSystemModel();
        Node t = thread(model, 2);
        model.rename(t.id(), "SensorTask");
        Node q = model.add(Kind.QUEUE, "Samples", 0, 0);
        model.configureResource(q.id(), new QueueSettings(4, 8, 4));
        String id = t.id().toString().replace("-", "");
        String filename = "user_thread_" + id + ".c";
        var first = VisualSystemGenerator.generate(model);
        String names = first.files().get("zew_names.h");
        assertTrue(names.contains("#define zew_named_entry_SensorTask zew_entry_" + id));
        assertTrue(names.contains("#define zew_named_start_SensorTask zew_start_" + id));
        assertTrue(names.contains("#define zew_named_obj_Samples zew_obj_"));
        assertTrue(first.files().get(filename).contains("void zew_entry_" + id));
        assertTrue(first.files().get("CMakeLists.txt").contains(filename));
        model.rename(t.id(), "SamplingTask");
        var renamed = VisualSystemGenerator.generate(model);
        assertEquals(first.files().get(filename), renamed.files().get(filename));
        assertEquals(first.files().get("zew_system.c"), renamed.files().get("zew_system.c"));
        assertFalse(renamed.files().get("zew_names.h").contains("SensorTask"));
        assertTrue(renamed.files().get("zew_names.h").contains("zew_named_entry_SamplingTask"));
        model.rename(q.id(), "SamplingTask");
        var duplicate = VisualSystemGenerator.generate(model);
        assertFalse(duplicate.files().get("zew_names.h").contains("zew_named_entry_SamplingTask"));
        assertTrue(duplicate.warnings().stream().anyMatch(w -> w.contains("duplicate or invalid identifier")));
        model.rename(q.id(), "bad */ #include \"evil.h\"");
        var invalid = VisualSystemGenerator.generate(model);
        assertFalse(invalid.files().get("zew_names.h").contains("evil.h"));
        assertTrue(invalid.files().get("GENERATION.txt").contains("no readable C alias"));
    }
    @Test public void genericConnectionsAndUnknownTimingRemainExplicit() {
        var model = new VisualSystemModel();
        Node t = model.add(Kind.THREAD, "T", 0, 0);
        model.configureThread(t.id(), new ThreadSettings(0, Activation.APERIODIC, 0, 0, 0, 512));
        Node component = model.add(Kind.COMPONENT, "Sensor", 0, 0);
        model.connect(t.id(), component.id());
        var result = VisualSystemGenerator.generate(model);
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("generic link")));
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("component")));
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("WCET unspecified")));
        assertFalse(result.files().get("prj.conf").contains("CONFIG_EVENTS"));
        assertFalse(result.files().get("zew_system.c").contains("k_sleep("));
        assertFalse(result.files().get("zew_system.c").contains("zew_generic_"));
    }
}
