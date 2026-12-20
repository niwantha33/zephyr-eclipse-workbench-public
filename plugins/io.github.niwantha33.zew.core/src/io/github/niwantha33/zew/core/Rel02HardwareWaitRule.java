// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Advisory source evidence for direct hardware polling; not a termination proof. */
final class Rel02HardwareWaitRule implements CodeRule {
    private static final int MAX_CHARS = 256 * 1024;
    private static final int MAX_EXPRESSION_TOKENS = 128;
    private static final Set<String> READS = Set.of(
            "sys_read8", "sys_read16", "sys_read32", "sys_read64",
            "gpio_pin_get", "gpio_pin_get_raw", "uart_irq_rx_ready",
            "uart_irq_tx_ready", "uart_irq_tx_complete", "uart_irq_is_pending");
    private static final Set<String> DELAYS = Set.of(
            "k_busy_wait", "k_sleep", "k_msleep", "k_usleep", "k_yield", "arch_spin_relax");
    private static final Pattern TOKEN = Pattern.compile(
            "[A-Za-z_][A-Za-z_0-9]*|[0-9][A-Za-z_0-9]*|&&|\\|\\||==|!=|<=|>=|->|::|\\S");
    private static final String VALUE = "(?:[A-Za-z_][A-Za-z_0-9]*|[0-9][A-Za-z_0-9]*)";
    private static final Pattern DIRECT = Pattern.compile(
            "! ?@read|@read(?: & " + VALUE + ")?(?: (?:==|!=|<|>|<=|>=) " + VALUE + ")?");

    private record Token(String text, int line) {}

    @Override public String id() { return "REL-02"; }
    @Override public String pack() { return "RELIABILITY"; }
    @Override public String name() { return "No endless wait on hardware"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.ADVISORY; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        int length = 0;
        for (String line : lines) {
            // Unsupported lexical forms can change the meaning of physical lines.
            if (line.length() >= MAX_CHARS - length || line.stripTrailing().endsWith("\\")
                    || line.contains("R\"") || line.contains("??") || line.contains("<%")
                    || line.contains("%>") || line.contains("<:") || line.contains(":>")) return List.of();
            length += line.length() + 1;
        }
        var tokens = new ArrayList<Token>();
        var cleaned = CodeLineCleaning.clean(lines, false);
        for (int i = 0; i < cleaned.size(); i++) {
            String line = cleaned.get(i);
            if (line.stripLeading().startsWith("#")) continue;
            var matcher = TOKEN.matcher(line);
            while (matcher.find()) tokens.add(new Token(matcher.group(), i + 1));
        }
        var findings = new ArrayList<CodeFinding>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (!at(tokens, i, "while") || !at(tokens, i + 1, "(")) continue;
            int close = matching(tokens, i + 1, "(", ")");
            if (close < 0 || close + 1 >= tokens.size()) continue;
            // Do not mistake a trailing braced do/while for a new empty loop.
            if (at(tokens, i - 1, "}")) continue;
            String read = directRead(tokens, i + 2, close);
            if (read == null) continue;
            boolean simple = delayOnly(tokens, close + 1);
            String message = simple
                    ? "Direct hardware polling with " + read + "(...) has no visible timeout or exit."
                    : "Termination unknown: direct hardware polling with " + read
                            + "(...) has a body that requires control-flow review.";
            findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, tokens.get(i).line(),
                    message, "Use a bounded retry or elapsed-time deadline and handle timeout; "
                            + "verify all exit paths and document intentional service loops."));
        }
        return findings;
    }

    private static boolean at(List<Token> tokens, int i, String value) {
        return i >= 0 && i < tokens.size() && tokens.get(i).text().equals(value);
    }

    /** Return the matching delimiter only within the supported expression bound. */
    private static int matching(List<Token> tokens, int start, String open, String close) {
        int depth = 0;
        int limit = Math.min(tokens.size(), start + MAX_EXPRESSION_TOKENS);
        for (int i = start; i < limit; i++) {
            if (at(tokens, i, open)) depth++;
            else if (at(tokens, i, close) && --depth == 0) return i;
        }
        return -1;
    }

    /**
     * Recognize only a direct read, optional negation, simple bit test or comparison.
     * Other guards (including explicit timeout/counter conditions) are outside this
     * recognizer. Absence of a finding does not establish that a guard is effective.
     */
    private static String directRead(List<Token> tokens, int start, int end) {
        var shape = new ArrayList<String>();
        String read = null;
        for (int i = start; i < end; i++) {
            String value = tokens.get(i).text();
            if (READS.contains(value) && at(tokens, i + 1, "(")) {
                if (read != null) return null;
                int close = matching(tokens, i + 1, "(", ")");
                if (close < 0 || close >= end) return null;
                read = value;
                shape.add("@read");
                i = close;
            } else if (!value.equals("(") && !value.equals(")")) {
                shape.add(value);
            }
        }
        return read != null && DIRECT.matcher(String.join(" ", shape)).matches() ? read : null;
    }

    /** Empty statement/block or a single recognized delay call, not arbitrary flow. */
    private static boolean delayOnly(List<Token> tokens, int start) {
        if (at(tokens, start, ";")) return true;
        boolean block = at(tokens, start, "{");
        int first = block ? start + 1 : start;
        if (block && at(tokens, first, "}")) return true;
        if (first >= tokens.size() || !DELAYS.contains(tokens.get(first).text())
                || !at(tokens, first + 1, "(")) return false;
        int close = matching(tokens, first + 1, "(", ")");
        if (close < 0 || !at(tokens, close + 1, ";")) return false;
        return !block || at(tokens, close + 2, "}");
    }
}
