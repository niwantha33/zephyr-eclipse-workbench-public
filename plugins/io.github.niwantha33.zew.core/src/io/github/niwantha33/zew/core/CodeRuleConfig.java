// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A resolved project rules setup: what the team changed from the pack
 * defaults. Only the changes live here — deleting a line from the config
 * returns that rule to its pack default. Warnings are the loader's
 * backward-compatibility notes (unknown rule IDs, newer versions, retired
 * rules); they never stop a run.
 */
public final class CodeRuleConfig {
    /** Config format version this loader understands. */
    public static final int CURRENT_VERSION = 1;

    private final int version;
    private final Map<String, CodeSeverity> severityOverrides;
    private final Set<String> off;
    private final List<String> warnings;
    private final Set<String> hp02AllowedNames;
    private final Set<String> hp02ExcludedDirectories;
    private final ReadabilityLimits readabilityLimits;

    /** Bounded engineering review thresholds, not a coding-standard certification. */
    public record ReadabilityLimits(int maxCodeLines, int maxDecisionScore, int maxNesting) {
        public ReadabilityLimits {
            if (maxCodeLines < 1 || maxCodeLines > 1000
                    || maxDecisionScore < 1 || maxDecisionScore > 100
                    || maxNesting < 1 || maxNesting > 16) {
                throw new IllegalArgumentException("Readability limits outside supported range");
            }
        }

        public static ReadabilityLimits defaults() {
            return new ReadabilityLimits(40, 10, 3);
        }
    }

    public CodeRuleConfig(int version, Map<String, CodeSeverity> severityOverrides,
                          Set<String> off, List<String> warnings) {
        this(version, severityOverrides, off, warnings, Set.of(), Set.of());
    }

    public CodeRuleConfig(int version, Map<String, CodeSeverity> severityOverrides,
                          Set<String> off, List<String> warnings,
                          Set<String> hp02AllowedNames, Set<String> hp02ExcludedDirectories) {
        this(version, severityOverrides, off, warnings, hp02AllowedNames,
                hp02ExcludedDirectories, ReadabilityLimits.defaults());
    }

    public CodeRuleConfig(int version, Map<String, CodeSeverity> severityOverrides,
                          Set<String> off, List<String> warnings,
                          Set<String> hp02AllowedNames, Set<String> hp02ExcludedDirectories,
                          ReadabilityLimits readabilityLimits) {
        this.version = version;
        this.severityOverrides = Map.copyOf(severityOverrides);
        this.off = Set.copyOf(off);
        this.warnings = List.copyOf(warnings);
        this.hp02AllowedNames = Set.copyOf(hp02AllowedNames);
        this.hp02ExcludedDirectories = Set.copyOf(hp02ExcludedDirectories);
        this.readabilityLimits = Objects.requireNonNull(readabilityLimits);
    }

    /** Pack defaults, no overrides, no warnings. Used when no config exists. */
    public static CodeRuleConfig defaults() {
        return new CodeRuleConfig(CURRENT_VERSION, Map.of(), Set.of(), List.of());
    }

    public int version() {
        return version;
    }

    /** Loader warnings for this config; empty when the config is clean. */
    public List<String> warnings() {
        return warnings;
    }

    public boolean isOff(String ruleId) {
        return off.contains(ruleId);
    }

    /** Effective severity for a rule: the team's override, or the pack default. */
    public CodeSeverity severityFor(CodeRule rule) {
        Objects.requireNonNull(rule);
        return severityOverrides.getOrDefault(rule.id(), rule.defaultSeverity());
    }

    /** Severity overrides the team set, by rule ID (immutable). */
    public Map<String, CodeSeverity> severityOverrides() {
        return severityOverrides;
    }

    /** Rule IDs the team turned off (immutable). */
    public Set<String> off() {
        return off;
    }
    /** Exact, case-sensitive project vocabulary exceptions for HP-02. */
    public Set<String> hp02AllowedNames() { return hp02AllowedNames; }

    /** Project-relative directory prefixes excluded only from HP-02. */
    public Set<String> hp02ExcludedDirectories() { return hp02ExcludedDirectories; }
    public ReadabilityLimits readabilityLimits() { return readabilityLimits; }
}
