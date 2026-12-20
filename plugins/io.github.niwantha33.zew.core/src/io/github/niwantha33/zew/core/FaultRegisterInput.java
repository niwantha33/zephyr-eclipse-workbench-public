// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Validates register values typed or pasted by the user (for example copied
 * from a debugger) and normalises them into the label format
 * {@link FaultLogAnalysis} already decodes. This is input checking only; it
 * never decodes faults itself and never invents a missing value.
 */
public final class FaultRegisterInput {
    public static final int MAX_INPUT_CHARS = 64 * 1024;
    public static final int MAX_LINES = 256;
    private static final Set<String> SUPPORTED = Set.of(
            "R0", "R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8", "R9", "R10", "R11", "R12",
            "SP", "MSP", "PSP", "LR", "PC", "XPSR", "CFSR", "HFSR", "BFAR", "MMFAR", "EXC_RETURN");

    public record Rejected(int line, String text, String reason) {}

    public record Result(String normalizedLog, List<String> provided, List<String> missing,
                         List<Rejected> rejected) {
        public Result {
            provided = List.copyOf(provided);
            missing = List.copyOf(missing);
            rejected = List.copyOf(rejected);
        }
        public boolean usable() { return !provided.isEmpty(); }
        /** Plain summary of what was refused and what is still missing; empty when input was complete. */
        public String notes() {
            var out = new StringBuilder();
            for (var r : rejected) out.append("Not used, line ").append(r.line()).append(": \"")
                    .append(r.text()).append("\" — ").append(r.reason()).append('\n');
            if (!missing.isEmpty()) out.append("Not provided: ").append(String.join(", ", missing))
                    .append(". Missing values stay missing; nothing was guessed.\n");
            return out.toString();
        }
    }

    private FaultRegisterInput() {}

    /**
     * Accepts one or more {@code NAME=value} or {@code NAME: value} entries per
     * line, separated by spaces or commas. Values are hexadecimal, with or
     * without a {@code 0x} prefix, 1–8 digits. Blank lines and lines starting
     * with {@code #} are ignored. Anything else is reported as rejected with
     * a reason, never silently dropped. Duplicate names are passed through so
     * the decoder's conflicting-value rule applies exactly as for a log file.
     */
    public static Result parse(String input) {
        if (input == null) throw new IllegalArgumentException("Register values are required.");
        if (input.length() > MAX_INPUT_CHARS)
            throw new IllegalArgumentException("Paste at most 64 KiB of register values.");
        String[] lines = input.split("\\R", -1);
        if (lines.length > MAX_LINES)
            throw new IllegalArgumentException("Paste at most " + MAX_LINES + " lines of register values.");
        var normalized = new StringBuilder();
        var provided = new LinkedHashSet<String>();
        var rejected = new ArrayList<Rejected>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] tokens = line.split("[\\s,;]+");
            for (int t = 0; t < tokens.length; t++) {
                String token = tokens[t];
                if (token.isEmpty()) continue;
                // Allow spaces around the separator: "PC: 0x1", "PC = 0x1".
                if ((token.endsWith(":") || token.endsWith("=")) && t + 1 < tokens.length)
                    token = token + tokens[++t];
                else if (!token.contains("=") && !token.contains(":") && t + 2 < tokens.length
                        && (tokens[t + 1].equals("=") || tokens[t + 1].equals(":")))
                    token = token + tokens[++t] + tokens[++t];
                parseToken(token, i + 1, normalized, provided, rejected);
            }
        }
        var missing = new ArrayList<String>();
        if (!provided.contains("PC")) missing.add("PC");
        if (!provided.contains("SP") && !provided.contains("MSP") && !provided.contains("PSP"))
            missing.add("SP/MSP/PSP");
        if (!provided.contains("CFSR")) missing.add("CFSR");
        if (!provided.contains("HFSR")) missing.add("HFSR");
        return new Result(normalized.toString(), List.copyOf(provided), missing, rejected);
    }

    private static void parseToken(String token, int line, StringBuilder normalized,
                                   Set<String> provided, List<Rejected> rejected) {
        int split = Math.max(token.indexOf('='), token.indexOf(':'));
        if (split <= 0 || split == token.length() - 1) {
            rejected.add(new Rejected(line, shorten(token),
                    "expected NAME=value, for example CFSR=0x00008200"));
            return;
        }
        String name = canonical(token.substring(0, split).trim().toUpperCase(Locale.ROOT));
        if (!SUPPORTED.contains(name)) {
            rejected.add(new Rejected(line, shorten(token),
                    "unknown register name; supported names are R0-R12, SP, MSP, PSP, LR, PC, "
                            + "XPSR, CFSR, HFSR, BFAR, MMFAR and EXC_RETURN"));
            return;
        }
        String raw = token.substring(split + 1).trim();
        String hex = raw.toLowerCase(Locale.ROOT).startsWith("0x") ? raw.substring(2) : raw;
        if (hex.isEmpty() || hex.length() > 8 || !hex.chars().allMatch(c -> Character.digit(c, 16) >= 0)) {
            rejected.add(new Rejected(line, shorten(token),
                    "value must be 1-8 hexadecimal digits, for example 0x00008200"));
            return;
        }
        long value = Long.parseUnsignedLong(hex, 16);
        normalized.append(name).append('=').append(String.format("0x%08X", value)).append('\n');
        provided.add(name);
    }

    private static String canonical(String name) {
        return switch (name) { case "R13" -> "SP"; case "R14" -> "LR"; case "R15" -> "PC"; default -> name; };
    }

    private static String shorten(String token) {
        return token.length() <= 80 ? token : token.substring(0, 77) + "...";
    }
}
