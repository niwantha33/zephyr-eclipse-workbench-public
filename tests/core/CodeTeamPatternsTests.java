// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import java.util.List;
import java.util.Map;

/**
 * Team pattern library: bounded loader, deterministic brief, and
 * rule-linked mismatch reading. No Eclipse runtime, no model call.
 */
public final class CodeTeamPatternsTests {
    private static int checks;

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static CodeFinding finding(String ruleId, int line) {
        return new CodeFinding(ruleId, "RELIABILITY", CodeSeverity.ADVISORY,
                "src/sensor.c", line, "Finding.", "Fix it.");
    }

    public static void main(String[] args) {
        // No file, no patterns, no warnings, no brief.
        check(CodeTeamPatterns.load(null).isEmpty(), "null text means no patterns");
        check(CodeTeamPatterns.load("  \n# only a comment\n").isEmpty(),
                "blank text means no patterns");
        check(CodeTeamPatterns.load(null).warnings().isEmpty(), "no file, no warnings");
        check(CodeTeamPatterns.empty().brief().isEmpty(), "no patterns, no brief");

        String text = """
                # Sensor team patterns
                version: 1
                team: Sensor team

                pattern: check-every-return
                kind: error-handling
                rule: REL-01
                why: A failed transfer nobody checks becomes wrong data.
                example: ret = spi_transfer(&ctx); if (ret < 0) { return ret; }
                avoid: spi_transfer(&ctx);

                pattern: name-the-number
                kind: naming
                rule: HP-03
                why: A named constant says what the value means.
                example: #define SENSOR_POLL_MS 500

                pattern: comments-say-why
                kind: comments
                why: The next reader can see what the code does; only we know why.
                """;
        var library = CodeTeamPatterns.load(text);
        check(library.warnings().isEmpty(), "clean file loads without warnings: "
                + library.warnings());
        check(library.team().equals("Sensor team"), "team name is read");
        check(library.patterns().size() == 3, "three patterns are read");
        var first = library.patterns().get(0);
        check(first.kind() == CodeTeamPatterns.Kind.ERROR_HANDLING, "kind is read");
        check(first.checkedByRule() && first.ruleId().equals("REL-01"),
                "rule link is read");
        check(library.patterns().get(1).example().equals("#define SENSOR_POLL_MS 500"),
                "a #define example survives whole, not cut as a comment");
        check(!library.patterns().get(2).checkedByRule(),
                "a pattern without a rule link is advice only");

        // The brief is deterministic plain text for any AI assistant.
        String brief = library.brief();
        check(brief.equals(CodeTeamPatterns.load(text).brief()),
                "same file, same brief");
        check(brief.contains("Write code in our team pattern (Sensor team)."),
                "brief names the team");
        check(brief.contains("1. check-every-return [error-handling]"),
                "brief numbers patterns in file order");
        check(brief.contains("Write like this: ret = spi_transfer(&ctx);"),
                "brief carries the example");
        check(brief.contains("Do not write: spi_transfer(&ctx);"),
                "brief carries the avoid shape");
        check(brief.contains("Our IDE checks this with rule REL-01."),
                "brief names the checking rule");
        check(brief.contains("human reviews and signs off"),
                "brief keeps the human sign-off honest");

        // Findings read back as broken patterns, by rule link only.
        var mismatches = library.mismatches(List.of(
                finding("REL-01", 10), finding("REL-01", 12), finding("HP-03", 20),
                finding("REL-02", 30)));
        check(mismatches.size() == 2, "only rule-linked patterns can mismatch");
        check(mismatches.get(0).pattern().name().equals("check-every-return")
                        && mismatches.get(0).findingCount() == 2,
                "finding count is per pattern");
        check(mismatches.get(0).summary().contains("broken by 2 findings"),
                "mismatch summary is plain words");
        check(library.mismatches(List.of()).isEmpty(), "no findings, no mismatches");
        check(library.mismatches(null).isEmpty(), "null findings, no mismatches");

        // Backward compatibility: everything unknown warns, never errors,
        // and what is understood is still applied.
        String future = """
                version: 99
                team: Future team
                mood: cheerful

                pattern: future-pattern
                kind: telepathy
                rule: XX-99
                why: From a newer tool.
                sparkle: yes

                pattern: check-every-return
                kind: error-handling
                rule: REL-01
                why: Still understood.
                """;
        var futureLibrary = CodeTeamPatterns.load(future);
        check(futureLibrary.patterns().size() == 2,
                "newer file still applies what is understood");
        check(futureLibrary.patterns().get(0).kind() == CodeTeamPatterns.Kind.OTHER,
                "unknown kind reads as other");
        check(!futureLibrary.patterns().get(0).checkedByRule(),
                "unknown rule ID drops only the link, not the pattern");
        check(futureLibrary.warnings().size() >= 4,
                "version, entry, kind, rule and key each warn: "
                        + futureLibrary.warnings());
        check(futureLibrary.brief().contains("future-pattern"),
                "brief still carries the understood patterns");

        // Retired rule links warn with the replacement, like .zew-rules.
        var retired = CodeTeamPatterns.load("""
                pattern: old-way
                rule: REL-99
                why: Retired rule.
                """, CodeRuleRegistry.withRetired(Map.of("REL-99", "REL-01")));
        check(retired.patterns().size() == 1 && !retired.patterns().get(0).checkedByRule(),
                "retired rule keeps the pattern, drops the link");
        check(retired.warnings().toString().contains("replaced by 'REL-01'"),
                "retired warning names the replacement");

        // Malformed input fails closed per pattern, never for the file.
        String messy = """
                why: before any pattern
                pattern: good-one
                why: Fine.
                pattern: good-one
                why: Duplicate name.
                pattern: not a plain name!
                why: Bad name.
                pattern: bare
                this line has no colon
                """;
        var messyLibrary = CodeTeamPatterns.load(messy);
        check(messyLibrary.patterns().size() == 2,
                "duplicate and bad-name patterns are ignored, good ones kept");
        check(messyLibrary.patterns().get(0).why().equals("Fine."),
                "first definition of a duplicate name wins");
        check(messyLibrary.warnings().size() >= 4,
                "each problem warns once: " + messyLibrary.warnings());

        // Bounds: pattern count and field length are capped with warnings.
        var many = new StringBuilder("version: 1\n");
        for (int i = 0; i < CodeTeamPatterns.MAX_PATTERNS + 5; i++) {
            many.append("pattern: p").append(i).append("\nwhy: w\n");
        }
        var capped = CodeTeamPatterns.load(many.toString());
        check(capped.patterns().size() == CodeTeamPatterns.MAX_PATTERNS,
                "pattern count is bounded");
        var longField = CodeTeamPatterns.load("pattern: long-why\nwhy: "
                + "x".repeat(CodeTeamPatterns.MAX_FIELD_CHARS + 50) + "\n");
        check(longField.patterns().get(0).why().length()
                        == CodeTeamPatterns.MAX_FIELD_CHARS,
                "over-long fields are shortened, not dropped");
        check(!longField.warnings().isEmpty(), "shortening warns");

        // The starter example is itself a clean pattern file.
        var starter = CodeTeamPatterns.load(CodeTeamPatterns.starterExample());
        check(starter.patterns().size() == 2 && starter.warnings().isEmpty(),
                "starter example loads clean: " + starter.warnings());
        check(starter.brief().contains("check-every-return"),
                "starter brief is usable as-is");

        System.out.println("CodeTeamPatternsTests: " + checks + " checks passed");
    }
}
