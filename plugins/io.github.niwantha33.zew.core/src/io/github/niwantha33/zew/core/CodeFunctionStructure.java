// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Shared bounded lexical structure for the HP-01 and HP-06 source reviews. */
final class CodeFunctionStructure {
    private static final int MAX_CHARS = 256 * 1024;
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*|&&|\\|\\||::|->|\\S");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*");
    private static final Pattern CONDITIONAL = Pattern.compile("^\\s*#\\s*(if|ifdef|ifndef|elif|else|endif)\\b.*");
    private static final Set<String> NON_FUNCTIONS = Set.of(
            "if", "for", "while", "switch", "catch", "sizeof", "alignof",
            "__attribute__", "__declspec", "decltype", "noexcept", "static_assert");
    record Token(String text, int line) {}
    record Function(int nameIndex, int start, int end) {}
    record Source(List<Token> tokens, int[] pairs, List<Function> functions) {}

    private CodeFunctionStructure() {}

    static Source parse(List<String> lines) {
        int length = 0;
        for (String line : lines) {
            if (line.length() >= MAX_CHARS - length || line.stripTrailing().endsWith("\\")
                    || line.contains("R\"") || line.contains("??") || line.contains("<%")
                    || line.contains("%>") || line.contains("<:") || line.contains(":>") || line.contains("%:")) return null;
            length += line.length() + 1;
        }
        var tokens = new ArrayList<Token>();
        var cleaned = CodeLineCleaning.clean(lines, false);
        for (int i = 0; i < cleaned.size(); i++) {
            String line = cleaned.get(i);
            // Without preprocessing, do not add mutually exclusive branches together.
            if (CONDITIONAL.matcher(line).matches()) return null;
            if (line.stripLeading().startsWith("#")) continue;
            var matcher = TOKEN.matcher(line);
            while (matcher.find()) tokens.add(new Token(matcher.group(), i + 1));
        }
        int[] pairs = pairDelimiters(tokens);
        if (pairs == null) return null;
        var functions = new ArrayList<Function>();
        for (int i = 0; i < tokens.size(); i++) {
            String text = tokens.get(i).text();
            if (text.equals("(") || text.equals("[")) {
                i = pairs[i];
                continue;
            }
            if (!text.equals("{")) continue;
            int end = pairs[i];
            if (i > 0 && at(tokens, i - 1, ")")) {
                int open = pairs[i - 1];
                int nameIndex = open - 1;
                if (nameIndex > 0 && isSimpleFunction(tokens, nameIndex)) {
                    functions.add(new Function(nameIndex, i + 1, end));
                }
            }
            i = end;
        }
        return new Source(List.copyOf(tokens), pairs, List.copyOf(functions));
    }

    private static boolean isSimpleFunction(List<Token> tokens, int name) {
        String value = tokens.get(name).text();
        if (!IDENTIFIER.matcher(value).matches() || NON_FUNCTIONS.contains(value)) return false;
        // A preceding type word or pointer is required; skip qualified/member definitions.
        String previous = tokens.get(name - 1).text();
        return IDENTIFIER.matcher(previous).matches() || previous.equals("*");
    }

    static boolean at(List<Token> tokens, int index, String value) {
        return index >= 0 && index < tokens.size() && tokens.get(index).text().equals(value);
    }

    private static int[] pairDelimiters(List<Token> tokens) {
        int[] pairs = new int[tokens.size()];
        Arrays.fill(pairs, -1);
        var stack = new ArrayDeque<Integer>();
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i).text();
            switch (token) {
                case "(", "[", "{" -> stack.push(i);
                case ")", "]", "}" -> {
                    if (stack.isEmpty()) return null;
                    int open = stack.pop();
                    String expected = token.equals(")") ? "(" : token.equals("]") ? "[" : "{";
                    if (!at(tokens, open, expected)) return null;
                    pairs[open] = i;
                    pairs[i] = open;
                }
                default -> { }
            }
        }
        return stack.isEmpty() ? pairs : null;
    }
}
