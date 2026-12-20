// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Read-only engineering report. Never certifies firmware or substitutes design values for observations. */
public final class VisualEngineeringReport {
    private VisualEngineeringReport() { }

    public record RuntimeEvidence(String trace, String build, long startNs, long endNs,
            String captureIdentity, Map<UUID, VisualRuntimeOverlay.Row> rows) {
        public RuntimeEvidence {
            Objects.requireNonNull(trace); Objects.requireNonNull(build);
            Objects.requireNonNull(captureIdentity);
            if (endNs <= startNs) throw new IllegalArgumentException("Invalid observation window.");
            rows = Map.copyOf(rows);
        }
    }
    public record Result(String design, String sha256, String report) { }

    public static Result create(VisualSystemModel source, RuntimeEvidence runtime) {
        String design = source.serialize();
        VisualSystemModel model = VisualSystemModel.parse(design);
        String digest = sha256(design);
        var scheduling = VisualSchedulingAnalysis.analyze(model);
        var risks = VisualResourceAnalysis.analyze(model);
        StringBuilder b = new StringBuilder("# Zephyr Visual System Designer — engineering report\n\n")
                .append("**Status: DESIGN REVIEW ONLY — NOT QUALIFIED**\n\n")
                .append("Design SHA-256 (UTF-8 snapshot): ").append(digest).append("\n\n")
                .append("Blocks: ").append(model.nodes().size()).append("; links: ").append(model.links().size()).append("\n\n")
                .append("## Architecture inventory\n\n");
        long stacks = 0, queues = 0;
        int missing = 0;
        for (Node n : model.nodes()) {
            b.append("### ").append(text(n.name())).append("\n\n")
                    .append("- Kind: ").append(n.kind()).append("; UUID: ").append(n.id()).append('\n')
                    .append("- Position: ").append(n.x()).append(", ").append(n.y()).append('\n');
            if (n.kind() == Kind.THREAD) {
                var optional = model.threadSettings(n.id());
                if (optional.isEmpty()) { missing++; b.append("- Thread configuration: UNKNOWN\n"); }
                else {
                    var t = optional.orElseThrow();
                    stacks += t.stackBytes();
                    b.append("- Priority: ").append(t.priority()).append("; activation: ").append(t.activation()).append('\n')
                            .append("- Release interval: ").append(timing(t.intervalUs()))
                            .append("; deadline: ").append(timing(t.deadlineUs()))
                            .append("; WCET: ").append(timing(t.wcetUs())).append('\n')
                            .append("- Requested stack: ").append(t.stackBytes()).append(" bytes\n");
                    for (String warning : t.warnings()) b.append("- Warning: ").append(text(warning)).append('\n');
                }
            } else if (VisualSystemModel.isResource(n.kind())) {
                var optional = model.resourceSettings(n.id());
                if (optional.isEmpty()) { missing++; b.append("- Resource configuration: UNKNOWN\n"); }
                else {
                    var r = optional.orElseThrow();
                    b.append("- Configuration: ").append(text(r.description())).append('\n');
                    if (r instanceof QueueSettings q) queues += (long)q.messageBytes() * q.capacity();
                }
            }
            model.sourceEvidence(n.id()).ifPresent(e -> b.append("- Historical lexical source: ")
                    .append(text(e.path())).append(':').append(e.line()).append('\n')
                    .append("- Source SHA-256: ").append(e.sha256()).append('\n')
                    .append("- Observation: ").append(text(e.observation())).append('\n'));
            b.append('\n');
        }
        b.append("## Requested memory subtotal\n\n")
                .append("- Configured thread stacks: ").append(stacks).append(" bytes\n")
                .append("- Configured queue payload buffers: ").append(queues).append(" bytes\n")
                .append("- Combined requested subtotal: ").append(stacks + queues).append(" bytes\n")
                .append("- Unconfigured thread/resource blocks: ").append(missing).append('\n')
                .append("- Excludes kernel objects, alignment/padding, ISR stacks, heap, workqueues and other firmware memory. Not a RAM-fit estimate.\n\n");
        b.append("## Architecture connections\n\n");
        for (Link l : model.links()) {
            b.append("- ").append(ref(model, l.source())).append(" → ").append(ref(model, l.target()))
                    .append(": ").append(l.operation());
            if (l.operation().needsMask()) b.append(" mask 0x").append(Long.toHexString(l.mask()));
            b.append('\n');
        }
        if (model.links().isEmpty()) b.append("No connections modeled.\n");
        b.append("\n## Scheduling analysis — conditional baseline\n\n")
                .append("- Known utilization: ").append(percent(scheduling.knownUtilization()))
                .append(scheduling.completeUtilization() ? " (complete modeled input)" : " (incomplete subtotal)").append('\n')
                .append("- Known overload: ").append(scheduling.overload()).append('\n')
                .append("- RMS sufficient-bound test: ").append(scheduling.rms()).append('\n');
        if (scheduling.rmsBound() != null) b.append("- RMS bound: ").append(percent(scheduling.rmsBound())).append('\n');
        for (var t : scheduling.tasks()) {
            b.append("- ").append(ref(model, t.id())).append(": ").append(t.verdict())
                    .append("; utilization ").append(t.utilization() == null ? "UNKNOWN" : percent(t.utilization()))
                    .append("; response ").append(t.responseUs() == null ? "UNKNOWN" : t.responseUs() + " µs").append('\n');
        }
        for (String limitation : scheduling.limitations()) b.append("- Limitation: ").append(text(limitation)).append('\n');
        b.append("\n## Resource-risk screening\n\n");
        for (var finding : risks.findings()) {
            b.append("- ").append(finding.code()).append(": ").append(text(finding.detail())).append('\n');
            for (UUID id : finding.nodes()) b.append("  - ").append(ref(model, id)).append('\n');
        }
        if (risks.findings().isEmpty()) b.append("No findings in the supported structural checks; not a safety pass.\n");
        for (String limitation : risks.limitations()) b.append("- Limitation: ").append(text(limitation)).append('\n');

        b.append("\n## State machines and sequence scenario\n\n");
        for (var s : model.behavior().states())
            b.append("- State ").append(text(s.name())).append(" [").append(s.id()).append("] of ")
                    .append(ref(model, s.thread())).append(s.initial() ? " (initial)" : "").append('\n');
        for (var t : model.behavior().transitions())
            b.append("- Transition ").append(t.from()).append(" → ").append(t.to()).append(": ").append(text(t.trigger())).append('\n');
        int step = 0;
        for (var m : model.behavior().messages())
            b.append("- Step ").append(++step).append(": ").append(ref(model, m.source())).append(" → ")
                    .append(ref(model, m.target())).append(": ").append(text(m.label())).append('\n');
        b.append("- Behavior is design intent, not execution evidence.\n");

        b.append("\n## Generation readiness\n\n");
        try {
            var generated = VisualSystemGenerator.generate(model);
            b.append("Scaffold generation accepted by current generator. No compiler/build executed.\n\n");
            for (String warning : generated.warnings()) b.append("- Warning: ").append(text(warning)).append('\n');
        } catch (IllegalArgumentException ex) {
            b.append("Scaffold generation rejected:\n\n");
            for (String line : ex.getMessage().split("\\R")) b.append("- ").append(text(line)).append('\n');
        }

        b.append("\n## Historical runtime evidence\n\n");
        if (runtime == null) b.append("Not attached. No measured CPU values reported.\n");
        else {
            b.append("- Saved trace: ").append(text(runtime.trace())).append('\n')
                    .append("- Selected build: ").append(text(runtime.build())).append('\n')
                    .append("- Capture identity: ").append(text(runtime.captureIdentity())).append('\n')
                    .append("- Analysis interval: ").append(runtime.startNs()).append("–").append(runtime.endNs()).append(" ns\n")
                    .append("- Explicit session mapping; labels are not proof of thread identity.\n");
            for (Node n : model.nodes()) if (n.kind() == Kind.THREAD) {
                var row = runtime.rows().get(n.id());
                b.append("- ").append(ref(model, n.id())).append(": ");
                if (row == null) b.append("UNMAPPED / UNAVAILABLE\n");
                else b.append(text(row.name())).append("; exclusive running ").append(row.runningNs())
                        .append(" ns; observed CPU ").append(row.percentage().toPlainString()).append("%\n");
            }
            b.append("- Historical saved-CTF data only. No continuous streaming or deadline proof.\n");
        }
        b.append("\n## Qualification checklist — independent owner review\n\n")
                .append("- [ ] Review design assumptions and imported source evidence against selected firmware.\n")
                .append("- [ ] Resolve or justify scheduling limitations and resource-risk findings.\n")
                .append("- [ ] Build generated scaffold for exact Zephyr revision, SDK and board; review map and RAM usage.\n")
                .append("- [ ] Qualify native Windows/Linux editor, persistence, undo/redo, and export workflows.\n")
                .append("- [ ] Verify complete trace acquisition, mappings, timing and resource behavior on hardware.\n")
                .append("- [ ] Record exact-head CI results, reviewer, target identity and acceptance evidence separately.\n")
                .append("\nThis report cannot record a pass, certify firmware or replace independent qualification.\n");
        return new Result(design, digest, b.toString());
    }

    private static String timing(long us) { return us == 0 ? "UNSPECIFIED / NOT APPLICABLE" : us + " µs"; }
    private static String percent(double ratio) { return String.format(Locale.ROOT, "%.4f%%", ratio * 100); }
    private static String ref(VisualSystemModel model, UUID id) { return text(model.node(id).name()) + " [" + id + "]"; }
    private static String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    // Escape user/source text for Markdown, including raw HTML, links and line/control injection.
    private static String text(String value) {
        if (value == null) return "UNKNOWN";
        StringBuilder out = new StringBuilder();
        value.codePoints().forEach(cp -> {
            if (Character.isISOControl(cp) || cp == 0x2028 || cp == 0x2029) out.append(' ');
            else if (cp < 128 && "\\\\`*_{}[]()#+-.!|<>~&".indexOf(cp) >= 0) out.append('\\').appendCodePoint(cp);
            else out.appendCodePoint(cp);
        });
        return out.toString();
    }
}
