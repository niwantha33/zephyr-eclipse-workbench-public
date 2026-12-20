// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * A team's own writing patterns — the team pattern library.
 *
 * <p>Direction: AI writes code, the IDE coaches it into human quality,
 * and the human understands and owns it. Humanize fixes what does not
 * match after the code arrives. The pattern library works before that:
 * the team writes down how it writes — naming, error-handling shape,
 * comment style, file layout, preferred APIs, banned constructs — and
 * the IDE turns that file into a plain-text brief the human can give to
 * any AI assistant before it writes code, so the code arrives in the
 * team's style from the start.</p>
 *
 * <p>The library lives in a project sidecar, {@code .zew-patterns}, next
 * to {@code .zew-rules}: outside source files, owned by the team, and
 * versioned with the project. The format is a small bounded line
 * reader in the same style as the rules config:</p>
 *
 * <pre>
 * version: 1
 * team: Sensor team
 *
 * pattern: check-every-return
 * kind: error-handling
 * rule: REL-01
 * why: A failed transfer nobody checks becomes wrong data.
 * example: ret = spi_transfer(&amp;ctx); if (ret &lt; 0) { return ret; }
 * avoid: spi_transfer(&amp;ctx);
 * </pre>
 *
 * <p>Backward compatibility matches {@code .zew-rules}: unknown keys,
 * unknown kinds, unknown rule IDs, newer versions and malformed lines
 * only ever produce warnings, never errors, and what is understood is
 * still applied. A pattern may name the rule that checks it
 * ({@code rule: REL-01}); that link is how a scan finding can be read
 * back as "this breaks our pattern", with no second analyser and no
 * guessed provenance.</p>
 *
 * <p>Honest limits: the brief is guidance the human carries to an
 * assistant. The IDE makes no model or network call and does not
 * control external AI tools. A pattern with no rule link is advice
 * only — nothing checks it automatically. Humanize and the explain-back
 * sign-off remain the enforcement side.</p>
 */
public final class CodeTeamPatterns {
    public static final String FILE_NAME = ".zew-patterns";
    public static final int CURRENT_VERSION = 1;
    public static final int MAX_PATTERNS = 64;
    public static final int MAX_NAME_CHARS = 64;
    public static final int MAX_FIELD_CHARS = 512;
    public static final int MAX_WARNINGS = 64;

    /** Pattern kinds the brief groups by. Unknown kinds warn and read as OTHER. */
    public enum Kind {
        NAMING("naming"), ERROR_HANDLING("error-handling"), COMMENTS("comments"),
        LAYOUT("layout"), API("api"), BANNED("banned"), REQUIRED("required"),
        OTHER("other");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        static Kind fromLabel(String value) {
            for (Kind kind : values()) {
                if (kind.label.equals(value)) return kind;
            }
            return null;
        }
    }

    /**
     * One team pattern. {@code ruleId} is empty when no rule checks the
     * pattern automatically; {@code example} and {@code avoid} are the
     * team's own short code shapes, carried as text, never executed.
     */
    public record Pattern(String name, Kind kind, String ruleId, String why,
                          String example, String avoid) {
        public Pattern {
            Objects.requireNonNull(name);
            Objects.requireNonNull(kind);
            Objects.requireNonNull(ruleId);
            Objects.requireNonNull(why);
            Objects.requireNonNull(example);
            Objects.requireNonNull(avoid);
        }

        /** True when an existing rule checks this pattern in a scan. */
        public boolean checkedByRule() {
            return !ruleId.isEmpty();
        }
    }

    private final int version;
    private final String team;
    private final List<Pattern> patterns;
    private final List<String> warnings;

    private CodeTeamPatterns(int version, String team, List<Pattern> patterns,
                             List<String> warnings) {
        this.version = version;
        this.team = team;
        this.patterns = List.copyOf(patterns);
        this.warnings = List.copyOf(warnings);
    }

    /** No pattern file: no patterns, no warnings. */
    public static CodeTeamPatterns empty() {
        return new CodeTeamPatterns(CURRENT_VERSION, "", List.of(), List.of());
    }

    public int version() {
        return version;
    }

    public String team() {
        return team;
    }

    public List<Pattern> patterns() {
        return patterns;
    }

    public List<String> warnings() {
        return warnings;
    }

    public boolean isEmpty() {
        return patterns.isEmpty();
    }

    /**
     * Read a {@code .zew-patterns} file. Null or blank text means no
     * patterns and no warnings. Every problem is a warning; the
     * patterns that are understood are still returned.
     */
    public static CodeTeamPatterns load(String text) {
        return load(text, CodeRuleRegistry.v1());
    }

    /** Load against a given registry, so tests can use a registry with retired rules. */
    public static CodeTeamPatterns load(String text, CodeRuleRegistry registry) {
        var warnings = new ArrayList<String>();
        if (text == null || text.isBlank()) return empty();
        int version = CURRENT_VERSION;
        String team = "";
        var patterns = new ArrayList<Pattern>();
        var seenNames = new LinkedHashMap<String, Integer>();
        PatternBuilder current = null;
        var lines = text.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            String line = stripComment(lines[i]).strip();
            int lineNo = i + 1;
            if (line.isEmpty()) continue;
            int colon = line.indexOf(':');
            if (colon < 0) {
                warn(warnings, "Could not understand line " + lineNo
                        + " ('" + line + "') — ignored.");
                continue;
            }
            String key = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).strip();
            switch (key) {
                case "version" -> {
                    if (current != null) {
                        warn(warnings, "'version' inside pattern '" + current.name
                                + "' (line " + lineNo + ") — ignored.");
                    } else {
                        version = readVersion(value, lineNo, version, warnings);
                    }
                }
                case "team" -> {
                    if (current != null) {
                        warn(warnings, "'team' inside pattern '" + current.name
                                + "' (line " + lineNo + ") — ignored.");
                    } else if (value.length() > MAX_FIELD_CHARS) {
                        warn(warnings, "Team name over " + MAX_FIELD_CHARS
                                + " characters (line " + lineNo + ") — ignored.");
                    } else {
                        team = value;
                    }
                }
                case "pattern" -> {
                    if (current != null) finish(current, patterns, seenNames, warnings);
                    current = new PatternBuilder(value, lineNo);
                }
                case "kind", "rule", "why", "example", "avoid" -> {
                    if (current == null) {
                        warn(warnings, "'" + key + "' before any 'pattern:' (line "
                                + lineNo + ") — ignored.");
                    } else {
                        current.read(key, value, lineNo, registry, warnings);
                    }
                }
                default -> warn(warnings, "Unknown entry '" + key + "' (line "
                        + lineNo + ") — ignored.");
            }
        }
        if (current != null) finish(current, patterns, seenNames, warnings);
        return new CodeTeamPatterns(version, team, patterns, warnings);
    }

    private static int readVersion(String value, int lineNo, int previous,
                                   List<String> warnings) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed <= 0) throw new NumberFormatException("Nonpositive version");
            if (parsed > CURRENT_VERSION) {
                warn(warnings, "Pattern file version " + parsed + " is newer than supported "
                        + "version " + CURRENT_VERSION + " (line " + lineNo
                        + ") — applying what is understood.");
            }
            return parsed;
        } catch (NumberFormatException error) {
            warn(warnings, "Could not read pattern file version '" + value + "' (line "
                    + lineNo + ") — keeping version " + previous + ".");
            return previous;
        }
    }

    private static void finish(PatternBuilder builder, List<Pattern> patterns,
                               Map<String, Integer> seenNames, List<String> warnings) {
        String name = builder.name;
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9_-]{0," + (MAX_NAME_CHARS - 1) + "}")) {
            warn(warnings, "Pattern name '" + name + "' (line " + builder.lineNo
                    + ") is not a plain name — pattern ignored.");
            return;
        }
        if (seenNames.containsKey(name)) {
            warn(warnings, "Pattern '" + name + "' is defined twice (lines "
                    + seenNames.get(name) + " and " + builder.lineNo
                    + ") — keeping the first.");
            return;
        }
        if (patterns.size() >= MAX_PATTERNS) {
            warn(warnings, "More than " + MAX_PATTERNS + " patterns — pattern '" + name
                    + "' (line " + builder.lineNo + ") and later ones are ignored.");
            return;
        }
        if (builder.why.isEmpty() && builder.example.isEmpty()) {
            warn(warnings, "Pattern '" + name + "' (line " + builder.lineNo
                    + ") has no 'why' and no 'example' — kept, but an assistant "
                    + "cannot learn much from a name alone.");
        }
        seenNames.put(name, builder.lineNo);
        patterns.add(builder.build());
    }

    private static void warn(List<String> warnings, String message) {
        if (warnings.size() < MAX_WARNINGS) warnings.add(message);
    }

    private static String stripComment(String line) {
        // Only a line whose first non-space character is '#' is a
        // comment. Inline '#' is kept: examples are C code, and
        // "example: #define POLL_MS 500" must survive whole.
        return line.stripLeading().startsWith("#") ? "" : line;
    }

    /** Mutable reader state for one pattern block. */
    private static final class PatternBuilder {
        final String name;
        final int lineNo;
        Kind kind = Kind.OTHER;
        String ruleId = "";
        String why = "";
        String example = "";
        String avoid = "";

        PatternBuilder(String name, int lineNo) {
            this.name = name;
            this.lineNo = lineNo;
        }

        void read(String key, String value, int line, CodeRuleRegistry registry,
                  List<String> warnings) {
            switch (key) {
                case "kind" -> {
                    Kind parsed = Kind.fromLabel(value.toLowerCase(Locale.ROOT));
                    if (parsed == null) {
                        warn(warnings, "Unknown kind '" + value + "' for pattern '" + name
                                + "' (line " + line + ") — reading it as 'other'.");
                    } else {
                        kind = parsed;
                    }
                }
                case "rule" -> ruleId = readRule(value, line, registry, warnings);
                case "why" -> why = bounded("why", value, line, warnings);
                case "example" -> example = bounded("example", value, line, warnings);
                case "avoid" -> avoid = bounded("avoid", value, line, warnings);
                default -> { /* unreachable: caller filters keys */ }
            }
        }

        private String readRule(String value, int line, CodeRuleRegistry registry,
                                List<String> warnings) {
            if (registry.isRetired(value)) {
                String replacement = registry.retired().get(value);
                warn(warnings, "Rule '" + value + "' for pattern '" + name + "' is retired"
                        + (replacement == null ? "" : " (replaced by '" + replacement + "')")
                        + " (line " + line + ") — pattern kept without a rule link.");
                return "";
            }
            if (registry.definition(value) == null) {
                warn(warnings, "Unknown rule ID '" + value + "' for pattern '" + name
                        + "' (line " + line + ") — pattern kept without a rule link.");
                return "";
            }
            return value;
        }

        private String bounded(String key, String value, int line, List<String> warnings) {
            if (value.length() > MAX_FIELD_CHARS) {
                warn(warnings, "'" + key + "' for pattern '" + name + "' is over "
                        + MAX_FIELD_CHARS + " characters (line " + line
                        + ") — shortened.");
                return value.substring(0, MAX_FIELD_CHARS);
            }
            return value;
        }

        Pattern build() {
            return new Pattern(name, kind, ruleId, why, example, avoid);
        }
    }

    /**
     * The plain-text brief the human gives to an AI assistant before it
     * writes code. Deterministic: the same pattern file always produces
     * the same brief. Empty when the team has written no patterns yet.
     */
    public String brief() {
        if (patterns.isEmpty()) return "";
        var text = new StringBuilder();
        text.append("Write code in our team pattern");
        if (!team.isEmpty()) text.append(" (").append(team).append(")");
        text.append(".\n");
        text.append("These patterns are how our team writes. Follow them from the "
                + "first line, so the code arrives in our style.\n");
        int number = 1;
        for (Pattern pattern : patterns) {
            text.append("\n").append(number++).append(". ").append(pattern.name())
                    .append(" [").append(pattern.kind().label()).append("]\n");
            if (!pattern.why().isEmpty()) {
                text.append("   Why: ").append(pattern.why()).append("\n");
            }
            if (!pattern.example().isEmpty()) {
                text.append("   Write like this: ").append(pattern.example()).append("\n");
            }
            if (!pattern.avoid().isEmpty()) {
                text.append("   Do not write: ").append(pattern.avoid()).append("\n");
            }
            if (pattern.checkedByRule()) {
                text.append("   Our IDE checks this with rule ")
                        .append(pattern.ruleId()).append(".\n");
            }
        }
        text.append("\nA human reviews and signs off every AI-written change here. "
                + "Code that follows these patterns is easier for that human to "
                + "understand and own.\n");
        return text.toString();
    }

    /**
     * Patterns a scan's findings break, by rule link, in pattern-file
     * order, each with its finding count. Patterns without a rule link
     * never appear: nothing checks them automatically, and this method
     * does not guess.
     */
    public List<Mismatch> mismatches(List<CodeFinding> findings) {
        if (findings == null || findings.isEmpty() || patterns.isEmpty()) return List.of();
        var counts = new LinkedHashMap<String, Integer>();
        for (CodeFinding finding : findings) {
            counts.merge(finding.ruleId(), 1, Integer::sum);
        }
        var result = new ArrayList<Mismatch>();
        for (Pattern pattern : patterns) {
            Integer count = pattern.checkedByRule() ? counts.get(pattern.ruleId()) : null;
            if (count != null) result.add(new Mismatch(pattern, count));
        }
        return List.copyOf(result);
    }

    /** One pattern broken by a scan, with how many findings broke it. */
    public record Mismatch(Pattern pattern, int findingCount) {
        public Mismatch {
            Objects.requireNonNull(pattern);
            if (findingCount < 1) {
                throw new IllegalArgumentException("findingCount must be positive");
            }
        }

        /** Plain one-line summary for a dialog or scan report. */
        public String summary() {
            return "Pattern '" + pattern.name() + "' (" + pattern.ruleId() + ") broken by "
                    + findingCount + (findingCount == 1 ? " finding" : " findings") + ".";
        }
    }

    /**
     * A small starter file a team can copy and edit. Shown when a
     * project has no {@code .zew-patterns} yet; never written for them.
     */
    public static String starterExample() {
        return """
                # Team pattern library — how our team writes code.
                # Give the brief from "Team Pattern Brief" to an AI assistant
                # before it writes code, so code arrives in our style.
                version: 1
                team: Our team

                pattern: check-every-return
                kind: error-handling
                rule: REL-01
                why: A failed transfer nobody checks becomes wrong data.
                example: ret = spi_transfer(&ctx); if (ret < 0) { return ret; }
                avoid: spi_transfer(&ctx);

                pattern: name-the-number
                kind: naming
                rule: HP-03
                why: A named constant says what the value means and why it was chosen.
                example: #define SENSOR_POLL_MS 500
                avoid: k_sleep(K_MSEC(500));
                """;
    }
}
