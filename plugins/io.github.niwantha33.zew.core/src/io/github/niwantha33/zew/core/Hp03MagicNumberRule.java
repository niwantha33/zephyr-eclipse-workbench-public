// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HP-03 — No magic numbers. Flags bare numeric literals (2 and above) used
 * in code, so a reader is not left guessing why a value was chosen.
 *
 * <p>What v1 deliberately leaves alone: 0 and 1 (idiomatic); literals on
 * {@code #define} lines (those are the named constants); array sizes
 * ({@code buf[2]}); {@code case} labels; named-constant definitions such as
 * {@code SENSOR_MODE = 3}; and floating-point literals. One finding is
 * reported per line, naming the first offending literal — the fix is the
 * same for the rest of the line.</p>
 */
final class Hp03MagicNumberRule implements CodeRule {
    // Consume the whole preprocessing-number-shaped token before deciding
    // whether it is a supported integer. Never report a float's exponent.
    private static final Pattern NUMBER = Pattern.compile(
            "(?<![\\w.])(?:[0-9]|\\.[0-9])(?:[eEpP][+-]|[\\w.])*+");
    private static final Pattern INTEGER = Pattern.compile(
            "(?:0[xX][0-9a-fA-F]++|[0-9]++)[uUlL]*+");
    private static final Pattern NAMED_CONSTANT = Pattern.compile(
            "^\\s*[A-Z][A-Z0-9_]*\\s*=");

    @Override public String id() { return "HP-03"; }
    @Override public String pack() { return "HUMAN-PATTERN"; }
    @Override public String name() { return "No magic numbers"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.ADVISORY; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        var findings = new ArrayList<CodeFinding>();
        var cleaned = CodeLineCleaning.clean(lines, false);
        for (int i = 0; i < cleaned.size(); i++) {
            String line = cleaned.get(i);
            String stripped = line.stripLeading();
            if (stripped.startsWith("#") || stripped.startsWith("case ")
                    || NAMED_CONSTANT.matcher(line).find()) continue;
            Matcher match = NUMBER.matcher(line);
            while (match.find()) {
                String literal = match.group();
                if (!INTEGER.matcher(literal).matches()) continue; // float or unsupported token
                if (isZeroOrOne(literal)) continue;
                if (inSquareBrackets(line, match.start(), match.end())) continue;
                findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, i + 1,
                        "Magic number '" + literal + "' — give it a name and say why "
                        + "this value.",
                        "Define a named constant with a comment saying why, "
                        + "e.g. #define SENSOR_SPI_HZ " + literal + ", then use the name."));
                break; // one finding per line
            }
        }
        return findings;
    }

    private static boolean isZeroOrOne(String literal) {
        try {
            String digits = literal.replaceFirst("^0[xX]", "");
            long value = literal.toLowerCase(java.util.Locale.ROOT).startsWith("0x")
                    ? Long.parseLong(digits.replaceAll("[uUlL]+$", ""), 16)
                    : Long.parseLong(literal.replaceAll("[uUlL]+$", ""));
            return value == 0 || value == 1;
        } catch (NumberFormatException error) {
            return false; // a literal too large to parse is still a magic number
        }
    }

    private static boolean inSquareBrackets(String line, int start, int end) {
        int before = start - 1;
        while (before >= 0 && Character.isWhitespace(line.charAt(before))) before--;
        if (before >= 0 && line.charAt(before) == '[') return true;
        int after = end;
        while (after < line.length() && Character.isWhitespace(line.charAt(after))) after++;
        return after < line.length() && line.charAt(after) == ']';
    }
}
