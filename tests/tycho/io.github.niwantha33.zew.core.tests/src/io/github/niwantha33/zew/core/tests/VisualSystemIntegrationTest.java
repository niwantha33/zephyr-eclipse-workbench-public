// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.*;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/** Cross-stage integration tests; synthetic source and trace observations, no target access. */
public class VisualSystemIntegrationTest {
    @Test public void sourceToArchitectureToAnalysisToScaffoldToReport() {
        var imported = VisualSourceImporter.discover(List.of(new VisualSourceImporter.Source("src/main.c", """
                K_MSGQ_DEFINE(samples, 4, 8, 4);
                K_MUTEX_DEFINE(lock);
                static void producer(void *a, void *b, void *c) {
                    k_mutex_lock(&lock, K_FOREVER);
                    k_msgq_put(&samples, a, K_NO_WAIT);
                    k_mutex_unlock(&lock);
                }
                static void consumer(void *a, void *b, void *c) {
                    k_msgq_get(&samples, a, K_FOREVER);
                }
                K_THREAD_DEFINE(adc, 1024, producer, NULL, NULL, NULL, 1, 0, 0);
                K_THREAD_DEFINE(dsp, 2048, consumer, NULL, NULL, NULL, 2, 0, 0);
                """)));
        var model = imported.model();
        assertEquals(4, model.nodes().size());
        assertEquals(4, model.links().size());
        var adc = node(model, "adc");
        var dsp = node(model, "dsp");
        var queue = node(model, "samples");
        assertTrue(model.threadSettings(adc.id()).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> VisualSystemGenerator.generate(model));
        model.configureThread(adc.id(), new ThreadSettings(1, Activation.PERIODIC, 5000, 5000, 1000, 1024));
        model.configureThread(dsp.id(), new ThreadSettings(2, Activation.PERIODIC, 10000, 10000, 2000, 2048));
        var idle = model.behavior().addState(adc.id(), "Idle");
        var acquire = model.behavior().addState(adc.id(), "Acquire");
        model.behavior().addTransition(idle.id(), acquire.id(), "Tick");
        model.behavior().addMessage(adc.id(), queue.id(), "Publish");
        model.behavior().addMessage(dsp.id(), queue.id(), "Consume");
        String snapshot = model.serialize();
        var restored = VisualSystemModel.parse(snapshot);
        assertEquals(snapshot, restored.serialize());
        assertEquals(model.sourceEvidence(adc.id()), restored.sourceEvidence(adc.id()));
        assertEquals(model.behavior().messages(), restored.behavior().messages());

        var schedule = VisualSchedulingAnalysis.analyze(restored);
        assertEquals(0.4, schedule.knownUtilization(), 1e-12);
        assertEquals(VisualSchedulingAnalysis.Rms.PASS, schedule.rms());
        assertEquals(List.of(1000L, 3000L), schedule.tasks().stream().map(VisualSchedulingAnalysis.Task::responseUs).toList());
        assertTrue(VisualResourceAnalysis.analyze(restored).findings().isEmpty());
        var generated = VisualSystemGenerator.generate(restored);
        assertEquals(generated, VisualSystemGenerator.generate(model));
        assertTrue(generated.files().get("zew_system.c").contains("K_MSGQ_DEFINE"));
        assertTrue(generated.files().get("zew_system.c").contains("k_msgq_put"));
        assertTrue(generated.files().get("zew_system.c").contains("k_mutex_unlock"));
        assertFalse(generated.files().get("main.c").contains("zew_start_"));

        var observed = VisualRuntimeOverlay.project(restored, Map.of(adc.id(), "ADC runtime"),
                List.of(new VisualRuntimeOverlay.Row("ADC runtime", 150_000, new BigDecimal("15"))));
        var runtime = new VisualEngineeringReport.RuntimeEvidence("synthetic capture", "synthetic build",
                0, 1_000_000, "test fixture", observed);
        var report = VisualEngineeringReport.create(restored, runtime);
        assertEquals(snapshot, report.design());
        assertTrue(report.report().contains("40.0000%"));
        assertTrue(report.report().contains("observed CPU 15%"));
        assertTrue(report.report().contains("UNMAPPED / UNAVAILABLE"));
        assertTrue(report.report().contains("Combined requested subtotal: 3104 bytes"));
        assertTrue(report.report().contains("NOT QUALIFIED"));
        assertEquals(report, VisualEngineeringReport.create(restored, runtime));
        assertEquals(snapshot, restored.serialize());
    }

    @Test public void architectureEditsInvalidateDependentBehaviorAndEvidence() {
        var model = VisualSourceImporter.discover(List.of(new VisualSourceImporter.Source("a.c",
                "K_THREAD_DEFINE(t, 512, entry, NULL, NULL, NULL, 1, 0, 0); K_MUTEX_DEFINE(m);"))).model();
        var t = node(model, "t");
        var m = node(model, "m");
        model.configureThread(t.id(), new ThreadSettings(1, Activation.PERIODIC, 100, 100, 10, 512));
        model.connect(new Link(t.id(), m.id(), Operation.MUTEX_LOCK, 0));
        var state = model.behavior().addState(t.id(), "Run");
        model.behavior().addTransition(state.id(), state.id(), "Retry");
        model.behavior().addMessage(t.id(), m.id(), "Lock");
        assertTrue(VisualResourceAnalysis.analyze(model).findings().stream()
                .anyMatch(f -> f.code() == VisualResourceAnalysis.Code.LOCK_WITHOUT_UNLOCK));
        var mapping = Map.of(t.id(), "t");
        var rows = List.of(new VisualRuntimeOverlay.Row("t", 1, BigDecimal.ONE));
        assertEquals(1, VisualRuntimeOverlay.project(model, mapping, rows).size());
        model.remove(t.id());
        assertTrue(model.links().isEmpty());
        assertTrue(model.behavior().states().isEmpty());
        assertTrue(model.behavior().transitions().isEmpty());
        assertTrue(model.behavior().messages().isEmpty());
        assertTrue(VisualRuntimeOverlay.project(model, mapping, rows).isEmpty());
        var restored = VisualSystemModel.parse(model.serialize());
        assertEquals(1, restored.nodes().size());
        assertEquals(model.sourceEvidence(m.id()), restored.sourceEvidence(m.id()));
        assertTrue(VisualEngineeringReport.create(restored, null).report().contains("NOT QUALIFIED"));
    }

    @Test public void namedTaskTimingAndRegenerationKeepIdentityAcrossStages() throws java.io.IOException {
        var model = new VisualSystemModel();
        var sensor = model.add(Kind.THREAD, "SensorTask", 40, 40);
        var worker = model.add(Kind.THREAD, "WorkerTask", 240, 40);
        model.configureThread(sensor.id(), new ThreadSettings(0, Activation.PERIODIC, 1000, 1000, 200, 512));
        model.configureThread(worker.id(), new ThreadSettings(1, Activation.PERIODIC, 2000, 2000, 300, 512));
        var root = java.nio.file.Files.createTempDirectory("vsd-integration-");
        try {
            var generated = VisualSystemGenerator.generate(model);
            for (var entry : generated.files().entrySet())
                java.nio.file.Files.writeString(root.resolve(entry.getKey()), entry.getValue());
            java.nio.file.Files.writeString(root.resolve("design.zewsystem"), model.serialize());
            var source = root.resolve("user_thread_" + sensor.id().toString().replace("-", "") + ".c");
            java.nio.file.Files.writeString(source, "/* application-owned source */");
            model.rename(sensor.id(), "AcquisitionTask");
            var restored = VisualSystemModel.parse(model.serialize());
            assertEquals(sensor.id(), node(restored, "AcquisitionTask").id());
            var analysis = VisualSchedulingAnalysis.analyze(restored,
                    new VisualSchedulingAnalysis.Interference(10, 20, 10, 1000));
            assertEquals(List.of(240L, 540L), analysis.tasks().stream()
                    .map(VisualSchedulingAnalysis.Task::responseUs).toList());
            var timeline = VisualSchedulingTimeline.simulate(restored, 4000);
            assertFalse(timeline.jobs().stream().anyMatch(VisualSchedulingTimeline.Job::missed));
            assertTrue(timeline.lanes().stream().anyMatch(l -> l.id().equals(sensor.id())
                    && l.name().equals("AcquisitionTask")));
            var plan = VisualSystemRegenerator.plan(root, restored);
            VisualSystemRegenerator.apply(plan, restored);
            assertEquals("/* application-owned source */", java.nio.file.Files.readString(source));
            assertTrue(java.nio.file.Files.readString(root.resolve("zew_names.h"))
                    .contains("zew_named_entry_AcquisitionTask"));
            assertEquals(restored.serialize(), java.nio.file.Files.readString(root.resolve("design.zewsystem")));
            var evidence = VisualRuntimeOverlay.cycleTiming(1000, 202000, 200);
            assertEquals("Elapsed above budget; CPU WCET unknown", evidence.budgetAssessment());
        } finally {
            try (var paths = java.nio.file.Files.walk(root)) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList())
                    java.nio.file.Files.deleteIfExists(path);
            }
        }
    }

    private static Node node(VisualSystemModel model, String name) {
        return model.nodes().stream().filter(n -> n.name().equals(name)).findFirst().orElseThrow();
    }
}
