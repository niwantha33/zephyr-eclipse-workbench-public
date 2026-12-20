// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** Bounded stdin adapter for the existing rule engine. No workspace execution. */
public final class CodeAssuranceMain {
    private static final int MAX_FILES = 256;
    private static final int MAX_SOURCE = 256 * 1024 - 1;
    private static final int MAX_TOTAL = 16 * 1024 * 1024;
    private static final int MAX_FINDINGS = 512;
    private static final Set<String> REQUIRED = Set.of(
            "REL-01", "REL-02", "REL-03", "REL-04", "REL-05", "REL-06",
            "R-01", "R-02", "R-03", "R-04", "R-05");

    private CodeAssuranceMain() {}

    private static String read(DataInputStream input, int max) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > max) throw new IOException("Invalid frame length");
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) throw new IOException("Incomplete frame");
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    /** Fixed ASCII output protocol deliberately omits source text and raw diagnostics. */
    public static void main(String[] args) throws IOException {
        if (args.length != 1 || !(args[0].equals("strict") || args[0].equals("advisory"))) {
            throw new IllegalArgumentException("Expected strict or advisory");
        }
        boolean strict = args[0].equals("strict");
        var input = new DataInputStream(System.in);
        var registry = CodeRuleRegistry.v1();
        var config = CodeRuleConfigLoader.load(read(input, 65536), registry);
        var deviations = new ArrayList<String>();
        if (!config.warnings().isEmpty() || config.version() != CodeRuleConfig.CURRENT_VERSION) {
            deviations.add("config-invalid-or-unsupported");
        }
        if (!config.off().isEmpty()) deviations.add("rules-disabled");
        if (config.severityOverrides().entrySet().stream().anyMatch(e ->
                REQUIRED.contains(e.getKey()) && e.getValue() != CodeSeverity.REQUIRED)) {
            deviations.add("required-severity-downgrade");
        }
        if (!config.hp02AllowedNames().isEmpty() || !config.hp02ExcludedDirectories().isEmpty()) {
            deviations.add("naming-exceptions");
        }
        var limits = config.readabilityLimits();
        var defaults = CodeRuleConfig.ReadabilityLimits.defaults();
        if (limits.maxCodeLines() > defaults.maxCodeLines()
                || limits.maxDecisionScore() > defaults.maxDecisionScore()
                || limits.maxNesting() > defaults.maxNesting()) {
            deviations.add("relaxed-readability-limits");
        }
        if (strict) {
            var severity = new HashMap<>(config.severityOverrides());
            for (String id : REQUIRED) severity.put(id, CodeSeverity.REQUIRED);
            config = new CodeRuleConfig(CodeRuleConfig.CURRENT_VERSION, severity, Set.of(), List.of(),
                    Set.of(), Set.of(), new CodeRuleConfig.ReadabilityLimits(
                    Math.min(defaults.maxCodeLines(), limits.maxCodeLines()),
                    Math.min(defaults.maxDecisionScore(), limits.maxDecisionScore()),
                    Math.min(defaults.maxNesting(), limits.maxNesting())));
        }
        for (String deviation : deviations) System.out.println("D\t" + deviation);
        for (var definition : registry.definitions().stream()
                .sorted(java.util.Comparator.comparing(CodeRuleRegistry.RuleDefinition::id)).toList()) {
            String id = definition.id();
            var severity = config.severityOverrides().getOrDefault(id, definition.defaultSeverity());
            System.out.println("P\t" + id + "\t" + severity.name() + "\t" + (config.isOff(id) ? "off" : "on"));
        }
        System.out.println("L\t" + config.readabilityLimits().maxCodeLines() + "\t"
                + config.readabilityLimits().maxDecisionScore() + "\t" + config.readabilityLimits().maxNesting());
        int count = input.readInt();
        if (count < 0 || count > MAX_FILES) throw new IOException("Invalid file count");
        long total = 0;
        for (int i = 0; i < count; i++) {
            String path = read(input, 16384);
            String content = read(input, MAX_SOURCE);
            total += content.getBytes(StandardCharsets.UTF_8).length;
            if (total > MAX_TOTAL) throw new IOException("Input budget exceeded");
            // Shared engine, without pretending that editor-side provenance is available.
            var report = CodeRuleEngine.check(path, content, config, registry);
            int emitted = 0;
            for (var finding : report.findings()) {
                if (emitted == MAX_FINDINGS) break;
                System.out.println("F\t" + i + "\t" + finding.ruleId() + "\t"
                        + finding.severity().name() + "\t" + finding.line());
                emitted++;
            }
            System.out.println("S\t" + i + "\t" + CodeAssuranceInputStatus.observation(content, emitted, MAX_FINDINGS));
        }
        if (input.read() != -1) throw new IOException("Trailing input");
        System.out.println("END");
    }
}
