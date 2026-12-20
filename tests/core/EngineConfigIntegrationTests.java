// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

public final class EngineConfigIntegrationTests {
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static void check(boolean value, String label) {
        checks++;
        if (!value) failures.add(label);
    }
    public static void main(String[] args) {
        for (String invalid : List.of("0", "-1", "-2147483648", "2147483648", "unknown")) {
            var config = CodeRuleConfigLoader.load("version: " + invalid + "\nseverity:\n  HP-03: required\n");
            check(config.version() == 1 && config.warnings().size() == 1
                    && config.severityOverrides().get("HP-03") == CodeSeverity.REQUIRED,
                    "invalid version warns, preserves valid settings: " + invalid);
        }
        var retained = CodeRuleConfigLoader.load("version: 2\nversion: 0\n");
        check(retained.version() == 2 && retained.warnings().size() == 2, "last valid version retained");
        var retired = new LinkedHashMap<String, String>();
        retired.put("OLD-01", null);
        retired.put("OLD-02", "REL-01");
        try {
            var registry = CodeRuleRegistry.withRetired(retired);
            retired.clear();
            check(registry.isRetired("OLD-01") && registry.retired().get("OLD-01") == null,
                    "retired without replacement retained independently");
            var config = CodeRuleConfigLoader.load("off:\n  - OLD-01\n  - OLD-02\n", registry);
            check(config.off().isEmpty() && config.warnings().size() == 2
                    && config.warnings().stream().anyMatch(w -> w.contains("OLD-01") && !w.contains("replaced"))
                    && config.warnings().stream().anyMatch(w -> w.contains("OLD-02") && w.contains("REL-01")),
                    "retired IDs warn and do not disable active rules");
            boolean immutable = false;
            try { registry.retired().put("OLD-03", null); } catch (UnsupportedOperationException expected) { immutable = true; }
            check(immutable, "retired map immutable");
        } catch (RuntimeException error) {
            check(false, "retired rule without replacement must not throw: " + error.getClass().getSimpleName());
        }
        var registry = CodeRuleRegistry.v1();
        check(registry.definitions().size() == 17 && registry.implementedRules().size() == 11,
                "catalogue versus executable source coverage");
        String source = "void update_sensor(void) {\nspi_read(buf);\nstep(500);\nstrcpy(dst, src);\n}";
        var provenance = CodeProvenance.empty();
        provenance.recordTyped(1, 2);
        provenance.recordAiAccepted(3, 3, "fixture");
        var config = CodeRuleConfigLoader.load("version: 1\nseverity:\n  HP-03: required\n  R-04: required\n  BAD-01: required\noff:\n  - R-03\n");
        var report = CodeRuleEngine.check("app.c", source, config, registry, provenance);
        check(report.findings().size() == 3 && report.errors().size() == 3 && report.hasErrors(), "integrated findings and effective severity");
        check(report.findings().stream().map(CodeFinding::ruleId).toList().equals(List.of("REL-01", "HP-03", "R-04")), "ordered rule IDs");
        check(report.findings().stream().map(CodeFinding::line).toList().equals(List.of(2, 3, 4)), "original source locations");
        check(report.configWarnings().size() == 1 && report.configWarnings().get(0).contains("BAD-01"), "loader warning propagated");
        check(report.findings().stream().noneMatch(f -> f.ruleId().equals("R-03")), "explicit rule exclusion applied");
        var defaults = CodeRuleEngine.check("app.c", source, CodeRuleConfig.defaults(), registry, provenance);
        check(defaults.findings().size() == 4 && defaults.errors().size() == 1
                && defaults.findings().stream().map(CodeFinding::ruleId).toList().equals(List.of("REL-01", "HP-03", "R-03", "R-04")), "default findings and same-line ordering");
        check(CodeRuleEngine.check("app.c", source).findings().stream().noneMatch(f -> f.ruleId().equals("R-04")), "absent provenance not fabricated");
        check(CodeRuleEngine.check("app.c", source, config, registry, provenance).equals(report), "deterministic repeated scan");
        check(CodeRuleEngine.check("app.c", null).findings().isEmpty(), "null source");
        check(registry.implementedRules().stream().noneMatch(r -> Set.of("REL-03", "REL-04", "REL-05", "HP-05", "R-01", "R-05").contains(r.id())), "no false source evidence coverage");
        if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
        System.out.println("EngineConfigIntegrationTests PASS: " + checks + " checks");
    }
}
