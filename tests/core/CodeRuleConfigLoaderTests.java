// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import java.util.Map;

/** .zew-rules loading: the spec example parses, and every compat case only warns, never errors. */
public final class CodeRuleConfigLoaderTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) {
        // The example config from the rules document parses cleanly.
        var spec = CodeRuleConfigLoader.load(
                "version: 1\n"
                + "packs:\n"
                + "  - RELIABILITY v1.0\n"
                + "  - HUMAN-PATTERN v1.0\n"
                + "  - RESPONSIBLE v1.0\n"
                + "severity:\n"
                + "  REL-02: required\n"
                + "off:\n"
                + "  - HP-05\n");
        check(spec.version() == 1, "spec config version is 1");
        check(spec.severityOverrides().get("REL-02") == CodeSeverity.REQUIRED,
                "spec config raises REL-02");
        check(spec.isOff("HP-05") && !spec.isOff("HP-03"),
                "spec config turns off HP-05 only");
        check(spec.warnings().isEmpty(),
                "both configured rules are implemented; no pending-rule warning: "
                        + spec.warnings());

        // Missing config means pack defaults, with no warnings.
        var missing = CodeRuleConfigLoader.load(null);
        check(missing.version() == 1 && missing.warnings().isEmpty()
                && missing.severityOverrides().isEmpty() && !missing.isOff("REL-01"),
                "missing config means defaults");
        check(CodeRuleConfigLoader.load("").warnings().isEmpty(),
                "blank config means defaults");

        // Unknown rule IDs warn and are ignored; the rest of the config still applies.
        var unknown = CodeRuleConfigLoader.load(
                "severity:\n"
                + "  REL-99: required\n"
                + "  HP-03: required\n"
                + "off:\n"
                + "  - NOPE-01\n");
        check(unknown.severityOverrides().get("HP-03") == CodeSeverity.REQUIRED
                && !unknown.severityOverrides().containsKey("REL-99")
                && !unknown.isOff("NOPE-01"),
                "unknown rule IDs are ignored, known ones still apply");
        check(unknown.warnings().size() == 2
                && unknown.warnings().stream().anyMatch(w -> w.contains("REL-99"))
                && unknown.warnings().stream().anyMatch(w -> w.contains("NOPE-01")),
                "unknown rule IDs produce one warning each");

        // A retired rule warns with its replacement and is ignored.
        var retiredRegistry = CodeRuleRegistry.withRetired(Map.of("REL-00", "REL-01"));
        var retired = CodeRuleConfigLoader.load(
                "severity:\n"
                + "  REL-00: required\n"
                + "  HP-03: advisory\n", retiredRegistry);
        check(!retired.severityOverrides().containsKey("REL-00")
                && retired.severityOverrides().get("HP-03") == CodeSeverity.ADVISORY,
                "retired rule is ignored, the rest still applies");
        check(retired.warnings().size() == 1
                && retired.warnings().get(0).contains("REL-00")
                && retired.warnings().get(0).contains("REL-01"),
                "retired rule warns with its replacement");

        // A config version newer than the loader warns and still applies.
        var newer = CodeRuleConfigLoader.load(
                "version: 99\n"
                + "off:\n"
                + "  - REL-01\n");
        check(newer.version() == 99 && newer.isOff("REL-01"),
                "newer config version still applies what is understood");
        check(newer.warnings().size() == 1 && newer.warnings().get(0).contains("99"),
                "newer config version warns");

        // A pack version newer than the registry warns; an unknown pack warns too.
        var packs = CodeRuleConfigLoader.load(
                "packs:\n"
                + "  - RELIABILITY v9.9\n"
                + "  - MADE-UP v1.0\n"
                + "  - RESPONSIBLE v1.0\n");
        check(packs.warnings().size() == 2
                && packs.warnings().stream().anyMatch(w -> w.contains("v9.9"))
                && packs.warnings().stream().anyMatch(w -> w.contains("MADE-UP")),
                "newer pack version and unknown pack each warn once");

        // A malformed line warns and is skipped; the rest still parses.
        var broken = CodeRuleConfigLoader.load(
                "severity:\n"
                + "  HP-03 required\n"
                + "  HP-03: required\n"
                + "nonsense here\n");
        check(broken.severityOverrides().get("HP-03") == CodeSeverity.REQUIRED,
                "malformed lines do not stop the rest of the config");
        check(broken.warnings().size() == 2,
                "each malformed line warns once: " + broken.warnings());

        // An unknown severity value warns and is ignored.
        var severity = CodeRuleConfigLoader.load("severity:\n  HP-03: loud\n");
        check(!severity.severityOverrides().containsKey("HP-03")
                && severity.warnings().size() == 1
                && severity.warnings().get(0).contains("loud"),
                "unknown severity value warns and is ignored");

        // Severity words are case-insensitive.
        var mixed = CodeRuleConfigLoader.load("severity:\n  HP-03: Required\n");
        check(mixed.severityOverrides().get("HP-03") == CodeSeverity.REQUIRED,
                "severity values are case-insensitive");

        // Comments and blank lines are ignored.
        var commented = CodeRuleConfigLoader.load(
                "# team rules\n"
                + "\n"
                + "off:  # nothing off yet\n"
                + "  - HP-03 # magic numbers are fine here\n");
        check(commented.isOff("HP-03") && commented.warnings().isEmpty(),
                "comments and blank lines are ignored");

        System.out.println("CodeRuleConfigLoaderTests PASS: " + checks + " checks");
    }
}
