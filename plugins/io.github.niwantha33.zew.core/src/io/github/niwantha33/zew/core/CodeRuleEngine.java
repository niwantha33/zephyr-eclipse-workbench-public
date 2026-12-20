// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Runs the implemented Responsible AI Code rules over one source file and
 * applies the project's config. Pure logic: it reads text, never the disk,
 * the network or hardware, so the same check can run live in the editor
 * and as a full scan.
 *
 * <p>A rule that is turned off in the config does not run. A severity
 * override changes how a finding is reported, never whether the rule runs.
 * Findings are ordered by line, then rule ID, so a scan reads top to bottom
 * like the file. Loader warnings ride along in the report — a config
 * problem is reported, never silent, and never fatal.</p>
 */
public final class CodeRuleEngine {
    private CodeRuleEngine() {}

    public record Report(String file, List<CodeFinding> findings,
                         List<String> configWarnings) {
        public Report {
            findings = List.copyOf(findings);
            configWarnings = List.copyOf(configWarnings);
        }

        /** Findings that block a merge or flash. */
        public List<CodeFinding> errors() {
            return findings.stream()
                    .filter(finding -> finding.severity() == CodeSeverity.REQUIRED)
                    .toList();
        }

        public boolean hasErrors() {
            return !errors().isEmpty();
        }

        /** Plain-language summary for the scan view. */
        public String summary() {
            if (findings.isEmpty()) return "No rule findings in " + file + ".";
            return findings.size() + (findings.size() == 1 ? " finding" : " findings")
                    + " in " + file + " (" + errors().size() + " required, "
                    + (findings.size() - errors().size()) + " advisory).";
        }
    }

    /** Check with pack defaults. */
    public static Report check(String file, String content) {
        return check(file, content, CodeRuleConfig.defaults(), CodeRuleRegistry.v1());
    }

    /** Check with a project config, against the default v1.0 registry. */
    public static Report check(String file, String content, CodeRuleConfig config) {
        return check(file, content, config, CodeRuleRegistry.v1());
    }

    /** Check with a project config against a given registry (tests, future packs). */
    public static Report check(String file, String content, CodeRuleConfig config,
                               CodeRuleRegistry registry) {
        return check(file, content, config, registry, null);
    }

    /**
     * Check with a project config, a registry, and the file's write-time
     * provenance. A null provenance means no provenance was supplied, and
     * rules that need it (R-04) report nothing; a non-null provenance is
     * passed through, even when empty.
     */
    public static Report check(String file, String content, CodeRuleConfig config,
                               CodeRuleRegistry registry, CodeProvenance provenance) {
        Objects.requireNonNull(file);
        Objects.requireNonNull(config);
        Objects.requireNonNull(registry);
        List<String> lines = content == null ? List.of() : List.of(content.split("\\R", -1));
        var findings = new ArrayList<CodeFinding>();
        for (CodeRule rule : registry.implementedRules()) {
            if (config.isOff(rule.id())) continue;
            CodeSeverity effective = config.severityFor(rule);
            for (CodeFinding finding : rule.check(file, lines, provenance, config)) {
                findings.add(finding.withSeverity(effective));
            }
        }
        findings.sort(Comparator.comparingInt(CodeFinding::line)
                .thenComparing(CodeFinding::ruleId));
        return new Report(file, findings, config.warnings());
    }
}
