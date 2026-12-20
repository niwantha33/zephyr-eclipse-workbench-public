// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** HP-04: narrow comment review prompts, not natural-language quality scoring. */
final class Hp04CommentRationaleRule implements CodeRule {
    private static final int MAX_CHARS = 256 * 1024;
    private static final int MAX_LINE = 4096;
    private static final String ID = "[A-Za-z_][A-Za-z_0-9]*";
    private static final Pattern SIMPLE = Pattern.compile(
            "(?:" + ID + "\\s*(?:\\+\\+|--|=\\s*[01])|return\\s+[01])\\s*;");
    private static final Pattern CHANGE = Pattern.compile("(" + ID + ")\\s*(\\+\\+|--)\\s*;");
    private static final Pattern ZERO = Pattern.compile("(" + ID + ")\\s*=\\s*0\\s*;");
    private static final Pattern RETURN = Pattern.compile("return\\s+([01])\\s*;");
    private static final Pattern IRQ = Pattern.compile(
            "(?:(?:(?:unsigned(?:\\s+int)?|int|uint32_t)\\s+)?" + ID + "\\s*=\\s*)?"
                    + "(?:irq_lock|arch_irq_lock)\\s*\\(\\s*\\)\\s*;");
    private static final Pattern BUSY = Pattern.compile("k_busy_wait\\s*\\([^;]*\\)\\s*;");
    private static final Pattern OPEN = Pattern.compile("^\\s*#\\s*(if|ifdef|ifndef)\\b.*");
    private static final Pattern CLOSE = Pattern.compile("^\\s*#\\s*endif\\b.*");
    private record Comment(boolean present, String lineText) {}

    @Override public String id() { return "HP-04"; }
    @Override public String pack() { return "HUMAN-PATTERN"; }
    @Override public String name() { return "Comments say why, not what"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.ADVISORY; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        int length = 0;
        for (String line : lines) {
            if (line.length() >= MAX_CHARS - length || line.length() > MAX_LINE
                    || line.stripTrailing().endsWith("\\") || line.contains("R\"")
                    || line.contains("??") || line.contains("<%") || line.contains("%>")
                    || line.contains("<:") || line.contains(":>") || line.contains("%:")) return List.of();
            length += line.length() + 1;
        }
        var comments = comments(lines);
        if (comments == null) return List.of();
        var cleaned = CodeLineCleaning.clean(lines, false);
        var findings = new ArrayList<CodeFinding>();
        int depth = 0;
        boolean previousCommentOnly = false;
        String previousText = null;
        for (int i = 0; i < cleaned.size(); i++) {
            String code = cleaned.get(i).strip();
            Comment comment = comments.get(i);
            if (OPEN.matcher(code).matches()) depth++;
            else if (CLOSE.matcher(code).matches()) {
                if (depth == 0) return List.of();
                depth--;
            }
            if (depth != 0 || code.startsWith("#")) {
                previousCommentOnly = false;
                previousText = null;
                continue;
            }
            if (!code.isBlank()) {
                String text = comment.lineText();
                if (text == null) text = previousText;
                if (text != null && redundant(code, text)) {
                    findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, i + 1,
                            "Comment appears to repeat this simple statement without additional rationale.",
                            "Remove a redundant comment or explain the reason, constraint or invariant when it is not obvious."));
                } else if (!comment.present() && !previousCommentOnly
                        && (IRQ.matcher(code).matches() || BUSY.matcher(code).matches())) {
                    findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, i + 1,
                            "Review engineering rationale: interrupt masking or busy waiting has no adjacent comment.",
                            "When not evident from the design, explain the protected invariant or hardware timing requirement; verify latency."));
                }
            }
            previousCommentOnly = code.isBlank() && comment.present();
            previousText = previousCommentOnly ? comment.lineText() : null;
        }
        return depth == 0 ? findings : List.of();
    }

    private static boolean redundant(String code, String comment) {
        String text = comment.strip();
        // Doxygen and documentation comments are not paraphrase candidates.
        if (text.startsWith("/") || text.startsWith("!")) return false;
        if (!SIMPLE.matcher(code).matches()) return false;
        if (code.replaceAll("\\s+", "").equals(text.replaceAll("\\s+", ""))) return true;
        if (text.endsWith(".")) text = text.substring(0, text.length() - 1).stripTrailing();
        var change = CHANGE.matcher(code);
        if (change.matches()) {
            return text.matches("(?i:" + (change.group(2).equals("++") ? "increment" : "decrement")
                    + ")\\s+" + Pattern.quote(change.group(1)));
        }
        var zero = ZERO.matcher(code);
        if (zero.matches()) {
            return text.matches("(?i:set)\\s+" + Pattern.quote(zero.group(1)) + "\\s+(?i:to)\\s+0");
        }
        var returned = RETURN.matcher(code);
        return returned.matches() && text.matches("(?i:return)\\s+" + returned.group(1));
    }

    /** Track actual comments, not comment delimiters inside quoted literals. */
    private static List<Comment> comments(List<String> lines) {
        var result = new ArrayList<Comment>(lines.size());
        boolean block = false;
        for (String line : lines) {
            boolean present = block;
            String text = null;
            char quote = 0;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                char next = i + 1 < line.length() ? line.charAt(i + 1) : 0;
                if (block) {
                    if (c == '*' && next == '/') { block = false; i++; }
                } else if (quote != 0) {
                    if (c == '\\') i++;
                    else if (c == quote) quote = 0;
                } else if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '/' && next == '*') {
                    block = true;
                    present = true;
                    i++;
                } else if (c == '/' && next == '/') {
                    present = true;
                    text = line.substring(i + 2);
                    break;
                }
            }
            if (quote != 0) return null;
            result.add(new Comment(present, text));
        }
        return block ? null : result;
    }
}
