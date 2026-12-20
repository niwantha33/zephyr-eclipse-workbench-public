// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** HP-02: narrow advisory review of placeholder-like declaration names. */
final class Hp02MeaningfulNameRule implements CodeRule {
    private static final int MAX_CHARS = 256 * 1024;
    private static final int MAX_LINE = 4096;
    private static final Pattern CONDITIONAL = Pattern.compile("^\\s*#\\s*(if|ifdef|ifndef|elif|else|endif)\\b.*");
    private static final Pattern OPEN_CONDITIONAL = Pattern.compile("^\\s*#\\s*(if|ifdef|ifndef)\\b.*");
    private static final Pattern END_CONDITIONAL = Pattern.compile("^\\s*#\\s*endif\\b.*");
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "(?:(?:foo|bar|baz|qux|blah|dummy|thing|stuff|var|variable|func|function)(?:_?[0-9]+)?"
                    + "|(?:tmp|temp|data|value)_?[0-9]+)");
    private static final String TYPE =
            "(?:void|bool|_Bool|char|short|int|long(?:\\s+long)?|float|double"
                    + "|(?:unsigned|signed)(?:\\s+(?:char|short|int|long(?:\\s+long)?))?"
                    + "|u?int(?:8|16|32|64)_t|size_t|ssize_t|uintptr_t|intptr_t"
                    + "|(?:struct|enum|union)\\s+[A-Za-z_][A-Za-z_0-9]*)";
    private static final Pattern DECLARATION = Pattern.compile(
            "^\\s*(?:(?:static|extern|inline|const|volatile|register|constexpr)\\s+){0,8}"
                    + TYPE + "(?:\\s+|(?=\\*))"
                    + "(?:\\*\\s*(?:(?:const|volatile)\\s+)?){0,4}"
                    + "([A-Za-z_][A-Za-z_0-9]*)(?=\\s*[;=\\[(])");

    @Override public String id() { return "HP-02"; }
    @Override public String pack() { return "HUMAN-PATTERN"; }
    @Override public String name() { return "Names say what it is"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.ADVISORY; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        return check(file, lines, null, CodeRuleConfig.defaults());
    }

    @Override
    public List<CodeFinding> check(String file, List<String> lines,
                                   CodeProvenance provenance, CodeRuleConfig config) {
        // Explicit project-relative directory scopes; do not infer licence or origin.
        String path = file.replace('\\', '/');
        if (config.hp02ExcludedDirectories().stream().anyMatch(dir -> path.startsWith(dir + "/"))) {
            return List.of();
        }
        int length = 0;
        for (String line : lines) {
            if (line.length() >= MAX_CHARS - length || line.length() > MAX_LINE
                    || line.stripTrailing().endsWith("\\") || line.contains("R\"")
                    || line.contains("??") || line.contains("<%") || line.contains("%>")
                    || line.contains("<:") || line.contains(":>") || line.contains("%:")) return List.of();
            length += line.length() + 1;
        }
        var cleaned = CodeLineCleaning.clean(lines, false);
        var findings = new ArrayList<CodeFinding>();
        int depth = 0;
        for (int i = 0; i < cleaned.size(); i++) {
            String line = cleaned.get(i);
            if (CONDITIONAL.matcher(line).matches()) {
                if (OPEN_CONDITIONAL.matcher(line).matches()) depth++;
                else if (END_CONDITIONAL.matcher(line).matches()) {
                    if (depth == 0) return List.of();
                    depth--;
                } else if (depth == 0) return List.of();
                continue;
            }
            if (depth != 0 || line.stripLeading().startsWith("#")) continue;
            var declaration = DECLARATION.matcher(line);
            if (!declaration.find()) continue;
            String name = declaration.group(1);
            if (!PLACEHOLDER.matcher(name).matches() || config.hp02AllowedNames().contains(name)) continue;
            String suffix = line.substring(declaration.end()).stripLeading();
            boolean function = suffix.startsWith("(");
            if (function && !definition(cleaned, i, suffix)) continue;
            findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, i + 1,
                    "Review placeholder-like " + (function ? "function" : "declaration")
                            + " name '" + name + "': its purpose is not apparent from the name alone.",
                    "Choose a name describing the operation, data, unit or role; retain established domain terminology when justified."));
        }
        return depth == 0 ? findings : List.of();
    }

    /** Single-line signatures only, with an opening brace on this or the next nonblank line. */
    private static boolean definition(List<String> lines, int line, String suffix) {
        int depth = 0;
        int close = -1;
        for (int i = 0; i < suffix.length(); i++) {
            char c = suffix.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && --depth == 0) {
                close = i;
                break;
            }
        }
        if (close < 0) return false;
        String remainder = suffix.substring(close + 1).stripLeading();
        if (remainder.startsWith("{")) return true;
        if (!remainder.isBlank()) return false;
        for (int i = line + 1; i < lines.size(); i++) {
            String next = lines.get(i).stripLeading();
            if (!next.isBlank()) return next.startsWith("{");
        }
        return false;
    }
}
