// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The rule catalogue: every rule defined by the Responsible AI Code rules
 * v1.0, which of them are implemented yet, the pack versions, and the
 * retired rules.
 *
 * <p>Backward compatibility lives here. Rule IDs are forever: a rule that
 * is retired is never deleted and its ID is never reused — it is recorded
 * in {@link #retired()} with the ID that replaced it (or null when nothing
 * replaced it), so an old config naming it gets a warning instead of an
 * error. New rules are added to the catalogue as ADVISORY first, so an old
 * project never suddenly fails. The catalogue is data, not code, so a
 * future pack version only has to extend the table in {@link #v1()}.</p>
 */
public final class CodeRuleRegistry {
    /** One rule as the catalogue knows it, whether implemented yet or not. */
    public record RuleDefinition(String id, String pack, String name,
                                 CodeSeverity defaultSeverity, boolean implemented) {
        public RuleDefinition {
            Objects.requireNonNull(id);
            Objects.requireNonNull(pack);
            Objects.requireNonNull(name);
            Objects.requireNonNull(defaultSeverity);
        }
    }

    private final Map<String, RuleDefinition> definitions;
    private final Map<String, String> packVersions;
    private final Map<String, String> retired;
    private final List<CodeRule> implemented;

    private CodeRuleRegistry(Map<String, RuleDefinition> definitions,
                             Map<String, String> packVersions,
                             Map<String, String> retired,
                             List<CodeRule> implemented) {
        this.definitions = Map.copyOf(definitions);
        this.packVersions = Map.copyOf(packVersions);
        // A retired ID may have no replacement, represented by a null value.
        var retiredCopy = new LinkedHashMap<>(retired);
        retiredCopy.keySet().forEach(Objects::requireNonNull);
        this.retired = Collections.unmodifiableMap(retiredCopy);
        this.implemented = List.copyOf(implemented);
    }

    /** The v1.0 catalogue from the rules document: 17 rules, 16 initial implementations (11 source, 4 build diagnostic, 1 ledger evidence). */
    public static CodeRuleRegistry v1() {
        return withRetired(Map.of());
    }

    /**
     * A registry like {@link #v1()} plus retired rules, for tests and for
     * future pack versions. Each entry maps a retired rule ID to the ID that
     * replaced it, or null when nothing replaced it.
     */
    public static CodeRuleRegistry withRetired(Map<String, String> retired) {
        var definitions = new LinkedHashMap<String, RuleDefinition>();
        add(definitions, "REL-01", "RELIABILITY", "Check every fallible return value",
                CodeSeverity.REQUIRED, true);
        add(definitions, "REL-02", "RELIABILITY", "No endless wait on hardware",
                CodeSeverity.ADVISORY, true);
        add(definitions, "REL-03", "RELIABILITY", "Initialise before use",
                CodeSeverity.ADVISORY, true);
        add(definitions, "REL-04", "RELIABILITY", "Check lengths before copy",
                CodeSeverity.ADVISORY, true);
        add(definitions, "REL-05", "RELIABILITY", "Acquire and release pair up",
                CodeSeverity.ADVISORY, true);
        add(definitions, "REL-06", "RELIABILITY", "No blocking in interrupt context",
                CodeSeverity.ADVISORY, true);
        add(definitions, "HP-01", "HUMAN-PATTERN", "One job per function",
                CodeSeverity.ADVISORY, true);
        add(definitions, "HP-02", "HUMAN-PATTERN", "Names say what it is",
                CodeSeverity.ADVISORY, true);
        add(definitions, "HP-03", "HUMAN-PATTERN", "No magic numbers",
                CodeSeverity.ADVISORY, true);
        add(definitions, "HP-04", "HUMAN-PATTERN", "Comments say why, not what",
                CodeSeverity.ADVISORY, true);
        add(definitions, "HP-05", "HUMAN-PATTERN", "No dead code",
                CodeSeverity.ADVISORY, true);
        add(definitions, "HP-06", "HUMAN-PATTERN", "Keep nesting shallow",
                CodeSeverity.ADVISORY, true);
        add(definitions, "R-01", "RESPONSIBLE", "No copied code without licence",
                CodeSeverity.REQUIRED, true);
        add(definitions, "R-02", "RESPONSIBLE", "No secrets in code",
                CodeSeverity.REQUIRED, true);
        add(definitions, "R-03", "RESPONSIBLE", "No unsafe functions",
                CodeSeverity.ADVISORY, true);
        add(definitions, "R-04", "RESPONSIBLE", "AI-written code is declared",
                // Starts Advisory, not Required: every line written before
                // provenance tracking existed has no record, so a Required
                // default would turn every existing file into errors. The
                // backward-compat contract says new rules start Advisory;
                // a team raises it to Required in .zew-rules when ready.
                CodeSeverity.ADVISORY, true);
        add(definitions, "R-05", "RESPONSIBLE", "Human sign-off before merge/flash",
                CodeSeverity.REQUIRED, false);
        var packVersions = Map.of(
                "RELIABILITY", "1.0",
                "HUMAN-PATTERN", "1.0",
                "RESPONSIBLE", "1.0");
        var implemented = List.of(
                (CodeRule) new Rel01ReturnValueRule(),
                new Rel02HardwareWaitRule(),
                new Rel06IsrBlockingRule(),
                new Hp01FunctionComplexityRule(),
                new Hp02MeaningfulNameRule(),
                new Hp03MagicNumberRule(),
                new Hp04CommentRationaleRule(),
                new Hp06ControlNestingRule(),
                new R02SecretRule(),
                new R03UnsafeApiRule(),
                new R04DeclaredAiRule());
        return new CodeRuleRegistry(definitions, packVersions, retired, implemented);
    }

    private static void add(Map<String, RuleDefinition> definitions, String id, String pack,
                            String name, CodeSeverity severity, boolean implemented) {
        definitions.put(id, new RuleDefinition(id, pack, name, severity, implemented));
    }

    /** All rules the catalogue knows, implemented or not. */
    public List<RuleDefinition> definitions() {
        return new ArrayList<>(definitions.values());
    }

    /** Source rules runnable without build evidence. REL-03 through REL-05 and HP-05 use BuildDiagnostics; R-01 uses the committed-source ledger. */
    public List<CodeRule> implementedRules() {
        return implemented;
    }

    /** Pack name to the version this registry supports, e.g. RELIABILITY -> "1.0". */
    public Map<String, String> packVersions() {
        return packVersions;
    }

    /** Retired rule ID to the ID that replaced it, or null when nothing did. */
    public Map<String, String> retired() {
        return retired;
    }

    /** The catalogue entry for an ID, or null when the ID is not known at all. */
    public RuleDefinition definition(String id) {
        return definitions.get(id);
    }

    public boolean isKnown(String id) {
        return definitions.containsKey(id);
    }

    public boolean isRetired(String id) {
        return retired.containsKey(id);
    }
}
