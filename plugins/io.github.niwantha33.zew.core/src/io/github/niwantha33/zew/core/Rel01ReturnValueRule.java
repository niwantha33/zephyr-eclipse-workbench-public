// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * REL-01 — Check every fallible return value. Flags a call to a function
 * that can fail when the call is a bare statement, so its return value is
 * discarded: a failed transfer then looks like success.
 *
 * <p>Limits, stated plainly. The v1 list of fallible names is a fixed set of
 * name fragments (transfer, read, write, alloc, open, send, receive) — it
 * does not know every fallible function in a project, and it only sees
 * single-line statements, so a bare call split over several lines is not
 * flagged. Only a single direct call with balanced delimiters and a trailing
 * semicolon is recognized; typed declarations and compound expressions are
 * outside this pattern. Dereferences and multiplication in arguments do not
 * make a call a declaration. Checked forms —
 * {@code if (call(...))}, {@code ret = call(...)} and
 * {@code return call(...)} — never produce a finding.</p>
 */
final class Rel01ReturnValueRule implements CodeRule {
    /** Name fragments of functions that can fail, in v1. Extend with care. */
    static final Set<String> FALLIBLE = Set.of(
            "transfer", "transceive", "read", "write", "alloc", "malloc",
            "calloc", "realloc", "open", "send", "recv");

    private static final Pattern BARE_CALL = Pattern.compile(
            "^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");

    @Override public String id() { return "REL-01"; }
    @Override public String pack() { return "RELIABILITY"; }
    @Override public String name() { return "Check every fallible return value"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.REQUIRED; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        var findings = new ArrayList<CodeFinding>();
        var cleaned = CodeLineCleaning.clean(lines, false);
        for (int i = 0; i < cleaned.size(); i++) {
            String line = cleaned.get(i);
            if (line.isBlank() || line.stripLeading().startsWith("#")) continue;
            var match = BARE_CALL.matcher(line);
            if (!match.find() || !standaloneCall(line, match.end() - 1)) continue;
            String called = match.group(1);
            String lower = called.toLowerCase(Locale.ROOT);
            if (FALLIBLE.stream().noneMatch(lower::contains)) continue;
            findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, i + 1,
                    "Return value of '" + called + "(...)' is discarded — a failed "
                    + "transfer looks like success.",
                    "Check the return value against the API contract before continuing; "
                    + "handle failure and partial success without repeating the call."));
        }
        return findings;
    }

    /** Find the first matching close, not the last parenthesis on the line. */
    private static boolean standaloneCall(String line, int open) {
        var expected = new ArrayDeque<Character>();
        for (int i = open; i < line.length(); i++) {
            char c = line.charAt(i);
            switch (c) {
                case '(' -> expected.push(')');
                case '[' -> expected.push(']');
                case '{' -> expected.push('}');
                case ')', ']', '}' -> {
                    if (expected.isEmpty() || expected.pop() != c) return false;
                    if (expected.isEmpty()) return line.substring(i + 1).strip().equals(";");
                }
                default -> { }
            }
        }
        return false;
    }
}
