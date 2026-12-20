// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayDeque;
import java.util.regex.Pattern;

/** Conservative scope warning, not a second rule engine or C/C++ parser. */
final class CodeAssuranceInputStatus {
    private static final Pattern DIRECTIVE = Pattern.compile("^\\s*#.*");
    private CodeAssuranceInputStatus() {}

    static boolean partial(String source) {
        boolean block = false;
        var delimiters = new ArrayDeque<Character>();
        for (String line : source.split("\\R", -1)) {
            // Some shared rules refuse these entire files. Do not hide that uncertainty.
            if (line.length() > 4096 || line.stripTrailing().endsWith("\\")
                    || line.contains("R\"") || line.contains("??") || line.contains("<%")
                    || line.contains("%>") || line.contains("<:") || line.contains(":>") || line.contains("%:")
                    || DIRECTIVE.matcher(line).matches()) return true;
            char quote = 0;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                char next = i + 1 < line.length() ? line.charAt(i + 1) : 0;
                if (Character.isISOControl(c) && c != '\t') return true;
                if (block) {
                    if (c == '*' && next == '/') { block = false; i++; }
                } else if (quote != 0) {
                    if (c == '\\') i++;
                    else if (c == quote) quote = 0;
                } else if (c == '/' && next == '/') {
                    break;
                } else if (c == '/' && next == '*') {
                    block = true;
                    i++;
                } else if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '(' || c == '[' || c == '{') {
                    delimiters.push(c);
                } else if (c == ')' || c == ']' || c == '}') {
                    char expected = c == ')' ? '(' : c == ']' ? '[' : '{';
                    if (delimiters.isEmpty() || delimiters.pop() != expected) return true;
                }
            }
            if (quote != 0) return true;
        }
        return block || !delimiters.isEmpty();
    }

    static String observation(String source, int emitted, int limit) {
        if (emitted >= limit) return "truncated";
        return partial(source) ? "partial-observation" : "lexical-observation";
    }
}
