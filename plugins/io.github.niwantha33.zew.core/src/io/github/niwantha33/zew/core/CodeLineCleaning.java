// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Small, bounded text cleaning shared by the rules. Removes C comments
 * (line and block, across lines) and, unless asked to keep them, string and
 * character literals — so a rule never flags code that only appears inside
 * a comment or a string. Removed characters are replaced with spaces, so
 * line numbers and column positions are preserved.
 *
 * <p>This is a text scan, not a C parser: it does not understand trigraphs,
 * line continuations inside strings, or digraphs. That is fine for the
 * rules that use it — they flag suspicious text, and a human confirms.</p>
 */
final class CodeLineCleaning {
    private CodeLineCleaning() {}

    /**
     * Clean every line. When {@code keepStrings} is false, string and
     * character literals are blanked too; when true they are kept (rules
     * that look for secrets need the literal values). The returned list has
     * exactly one entry per input line, in the same order.
     */
    static List<String> clean(List<String> lines, boolean keepStrings) {
        var cleaned = new ArrayList<String>(lines.size());
        boolean inBlockComment = false;
        for (String line : lines) {
            var out = new StringBuilder(line.length());
            boolean inString = false;
            boolean inChar = false;
            boolean escaped = false;
            int i = 0;
            while (i < line.length()) {
                char c = line.charAt(i);
                char next = i + 1 < line.length() ? line.charAt(i + 1) : '\0';
                if (inBlockComment) {
                    out.append(' ');
                    if (c == '*' && next == '/') {
                        out.append(' ');
                        inBlockComment = false;
                        i += 2;
                    } else {
                        i++;
                    }
                    continue;
                }
                if (inString) {
                    out.append(keepStrings ? c : ' ');
                    if (escaped) escaped = false;
                    else if (c == '\\') escaped = true;
                    else if (c == '"') inString = false;
                    i++;
                    continue;
                }
                if (inChar) {
                    out.append(keepStrings ? c : ' ');
                    if (escaped) escaped = false;
                    else if (c == '\\') escaped = true;
                    else if (c == '\'') inChar = false;
                    i++;
                    continue;
                }
                if (c == '/' && next == '*') {
                    out.append("  ");
                    inBlockComment = true;
                    i += 2;
                } else if (c == '/' && next == '/') {
                    while (i < line.length()) {
                        out.append(' ');
                        i++;
                    }
                } else if (c == '"') {
                    out.append(keepStrings ? c : ' ');
                    inString = true;
                    i++;
                } else if (c == '\'') {
                    out.append(keepStrings ? c : ' ');
                    inChar = true;
                    i++;
                } else {
                    out.append(c);
                    i++;
                }
            }
            cleaned.add(out.toString());
        }
        return cleaned;
    }
}
