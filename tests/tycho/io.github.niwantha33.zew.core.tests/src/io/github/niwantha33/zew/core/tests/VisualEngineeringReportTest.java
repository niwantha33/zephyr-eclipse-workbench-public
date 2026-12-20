// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualEngineeringReport;
import io.github.niwantha33.zew.core.VisualRuntimeOverlay;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualEngineeringReportTest {
    @Test public void deterministicSnapshotIncludesEngineeringEvidence() throws Exception {
        var model = new VisualSystemModel();
        var t = model.add(Kind.THREAD, "ADC", 0, 0);
        var q = model.add(Kind.QUEUE, "Samples", 10, 10);
        model.configureThread(t.id(), new ThreadSettings(1, Activation.PERIODIC, 5000, 5000, 1000, 1024));
        model.configureResource(q.id(), new QueueSettings(16, 8, 4));
        model.connect(new Link(t.id(), q.id(), Operation.QUEUE_PUT, 0));
        model.recordSourceEvidence(q.id(), new SourceEvidence("src/main.c", 7, "a".repeat(64), "K_MSGQ_DEFINE"));
        var idle = model.behavior().addState(t.id(), "Idle");
        model.behavior().addTransition(idle.id(), idle.id(), "Retry");
        model.behavior().addMessage(t.id(), q.id(), "Publish");
        var report = VisualEngineeringReport.create(model, null);
        assertEquals(report, VisualEngineeringReport.create(model, null));
        assertEquals(model.serialize(), report.design());
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(report.design().getBytes(StandardCharsets.UTF_8))), report.sha256());
        String text = report.report();
        assertTrue(text.contains("NOT QUALIFIED"));
        assertTrue(text.contains("Combined requested subtotal: 1152 bytes"));
        assertTrue(text.contains("20.0000%"));
        assertTrue(text.contains("MEETS_BASELINE"));
        assertTrue(text.contains("QUEUE_NO_CONSUMER"));
        assertTrue(text.contains("a".repeat(64)));
        assertTrue(text.contains("Retry"));
        assertTrue(text.contains("Publish"));
        assertTrue(text.contains("No compiler/build executed"));
        assertTrue(text.contains("No measured CPU values reported"));
        assertEquals(model.serialize(), report.design());
    }

    @Test public void incompleteDesignDoesNotBecomeQualified() {
        var model = new VisualSystemModel();
        model.add(Kind.THREAD, "Unknown", 0, 0);
        model.add(Kind.TIMER, "Timer", 0, 0);
        var report = VisualEngineeringReport.create(model, null).report();
        assertTrue(report.contains("Thread configuration: UNKNOWN"));
        assertTrue(report.contains("Resource configuration: UNKNOWN"));
        assertTrue(report.contains("incomplete subtotal"));
        assertTrue(report.contains("NOT_ANALYZED"));
        assertTrue(report.contains("Scaffold generation rejected"));
        assertTrue(report.contains("Unconfigured thread/resource blocks: 2"));
        assertTrue(report.contains("- [ ]"));
        assertFalse(report.contains("- [x]"));
    }

    @Test public void runtimeEvidenceRemainsSeparateFromDesignAssumptions() {
        var model = new VisualSystemModel();
        var a = model.add(Kind.THREAD, "A", 0, 0);
        model.add(Kind.THREAD, "B", 0, 0);
        model.configureThread(a.id(), new ThreadSettings(0, Activation.PERIODIC, 100, 100, 25, 512));
        var evidence = new VisualEngineeringReport.RuntimeEvidence("capture", "build", 0, 1000, "stamp",
                Map.of(a.id(), new VisualRuntimeOverlay.Row("trace A", 150, new BigDecimal("15"))));
        var report = VisualEngineeringReport.create(model, evidence).report();
        assertTrue(report.contains("25.0000%"));
        assertTrue(report.contains("observed CPU 15%"));
        assertTrue(report.contains("UNMAPPED / UNAVAILABLE"));
        assertTrue(report.contains("Historical saved-CTF"));
        assertTrue(report.contains("No continuous streaming"));
        assertThrows(IllegalArgumentException.class,
                () -> new VisualEngineeringReport.RuntimeEvidence("a", "b", 5, 5, "stamp", Map.of()));
    }

    @Test public void escapesImportedOrUserControlledMarkdown() {
        var model = new VisualSystemModel();
        model.add(Kind.THREAD, "<script> [click](https://example.com) *bold*", 0, 0);
        var report = VisualEngineeringReport.create(model, null).report();
        assertFalse(report.contains("<script>"));
        assertFalse(report.contains("[click](https://example.com)"));
        assertTrue(report.contains("\\<script\\>"));
    }
}
