// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Humanize: deterministic, previewable coaching transforms for AI-written
 * code. AI writes, the IDE coaches, the human accepts or rejects each
 * change and still owns the result.
 *
 * <p>It only proposes changes for lines whose write-time provenance is
 * {@link CodeOrigin#AI_ACCEPTED}, and only for safe coaching findings:</p>
 *
 * <ul>
 *   <li>HP-03: extract a magic integer into a clearly marked named-constant
 *       placeholder for the human to rename and explain;</li>
 *   <li>HP-04: insert a why-comment placeholder for the human to complete;</li>
 *   <li>REL-01: capture a discarded fallible return value into a clearly
 *       marked placeholder variable with a TODO check skeleton. The real
 *       return type and the failure handling are never invented: the human
 *       supplies both, so the skeleton deliberately does not compile until
 *       it is completed.</li>
 * </ul>
 *
 * <p>Unknown, typed and pasted lines are left alone: provenance is never
 * guessed. Dead code is not removed here, because a compiler warning is
 * evidence for review, not permission to delete. Nothing is rewritten by
 * proposing a plan; the editor shows the preview and applies only the
 * changes the human selected. Humanized lines remain AI-written for
 * provenance and sign-off purposes.</p>
 */
public final class CodeHumanize {
    /** Same order of bound as the saved-file rule check. */
    public static final int MAX_CONTENT_CHARS = 256 * 1024;
    /** A preview a human can actually review. */
    public static final int MAX_CHANGES = 50;
    private static final int MAX_LINE_CHARS = 4096;

    private static final Pattern NUMBER = Pattern.compile(
            "(?<![\\w.])(?:[0-9]|\\.[0-9])(?:[eEpP][+-]|[\\w.])*+");
    private static final Pattern INTEGER = Pattern.compile(
            "(?:0[xX][0-9a-fA-F]++|[0-9]++)[uUlL]*+");
    private static final Pattern NAMED_CONSTANT = Pattern.compile(
            "^\\s*[A-Z][A-Z0-9_]*\\s*=");
    /** Same bare-call shape REL-01 flags; the finding decides fallibility. */
    private static final Pattern BARE_CALL = Pattern.compile(
            "^(\\s*)([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");

    private CodeHumanize() {}

    /** One inserted line, in original 1-based coordinates. */
    public record Insertion(int beforeLine, String text) {
        public Insertion {
            if (beforeLine < 1) throw new IllegalArgumentException("beforeLine must be 1-based");
            Objects.requireNonNull(text);
        }
    }

    /** One exact token replacement, in original line/column coordinates. */
    public record Replacement(int line, int start, int end, String before, String after) {
        public Replacement {
            if (line < 1 || start < 0 || end < start) {
                throw new IllegalArgumentException("replacement coordinates are invalid");
            }
            Objects.requireNonNull(before);
            Objects.requireNonNull(after);
        }
    }

    /** One independently selectable coaching change. */
    public record Change(String id, String ruleId, int line, String title,
                         String preview, List<Insertion> insertions,
                         List<Replacement> replacements) {
        public Change {
            Objects.requireNonNull(id);
            Objects.requireNonNull(ruleId);
            Objects.requireNonNull(title);
            Objects.requireNonNull(preview);
            insertions = List.copyOf(insertions);
            replacements = List.copyOf(replacements);
        }
    }

    /** A bounded plan bound to the exact original content it was made from. */
    public record Plan(String file, String originalContent, List<Change> changes) {
        public Plan {
            Objects.requireNonNull(file);
            originalContent = originalContent == null ? "" : originalContent;
            changes = List.copyOf(changes);
        }

        public boolean isEmpty() {
            return changes.isEmpty();
        }

        /** Human-readable preview for the selected changes, in plan order. */
        public String preview(Set<String> selectedIds) {
            Set<String> selected = selectedIds == null ? Set.of() : selectedIds;
            var out = new StringBuilder();
            for (Change change : changes) {
                if (!selected.contains(change.id())) continue;
                if (!out.isEmpty()) out.append("\n\n");
                out.append(change.title()).append("\n").append(change.preview());
            }
            return out.toString();
        }

        /**
         * Apply only the selected changes. Empty when nothing is selected
         * or when a change no longer matches the original content; the
         * caller must write nothing in that case.
         */
        public Optional<String> apply(Set<String> selectedIds) {
            Set<String> selected = selectedIds == null ? Set.of() : selectedIds;
            List<Change> chosen = changes.stream()
                    .filter(change -> selected.contains(change.id()))
                    .toList();
            if (chosen.isEmpty()) return Optional.empty();

            String newline = originalContent.contains("\r\n") ? "\r\n" : "\n";
            List<String> lines = List.of(originalContent.split("\\R", -1));
            Map<Integer, List<Insertion>> insertions = new LinkedHashMap<>();
            Map<Integer, List<Replacement>> replacements = new LinkedHashMap<>();
            for (Change change : chosen) {
                for (Insertion insertion : change.insertions()) {
                    if (insertion.beforeLine() > lines.size() + 1) return Optional.empty();
                    insertions.computeIfAbsent(insertion.beforeLine(), ignored -> new ArrayList<>())
                            .add(insertion);
                }
                for (Replacement replacement : change.replacements()) {
                    if (replacement.line() > lines.size()) return Optional.empty();
                    String line = lines.get(replacement.line() - 1);
                    if (replacement.end() > line.length()
                            || !line.substring(replacement.start(), replacement.end())
                                    .equals(replacement.before())) {
                        return Optional.empty();
                    }
                    replacements.computeIfAbsent(replacement.line(), ignored -> new ArrayList<>())
                            .add(replacement);
                }
            }

            var out = new ArrayList<String>();
            for (int lineNumber = 1; lineNumber <= lines.size(); lineNumber++) {
                for (Insertion insertion : insertions.getOrDefault(lineNumber, List.of())) {
                    out.add(insertion.text());
                }
                out.add(applyReplacements(lines.get(lineNumber - 1),
                        replacements.getOrDefault(lineNumber, List.of())));
                if (out.get(out.size() - 1) == null) return Optional.empty();
            }
            for (Insertion insertion : insertions.getOrDefault(lines.size() + 1, List.of())) {
                out.add(insertion.text());
            }
            String result = String.join(newline, out);
            return result.length() <= MAX_CONTENT_CHARS
                    ? Optional.of(result) : Optional.empty();
        }

        private static String applyReplacements(String line, List<Replacement> replacements) {
            if (replacements.isEmpty()) return line;
            List<Replacement> sorted = replacements.stream()
                    .sorted(Comparator.comparingInt(Replacement::start).reversed())
                    .toList();
            String result = line;
            int nextStart = Integer.MAX_VALUE;
            for (Replacement replacement : sorted) {
                if (replacement.end() > nextStart) return null; // overlap: fail closed
                result = result.substring(0, replacement.start()) + replacement.after()
                        + result.substring(replacement.end());
                nextStart = replacement.start();
            }
            return result;
        }
    }

    /**
     * Propose Humanize changes from existing rule findings. Pure logic:
     * no disk, editor, network or model call.
     */
    public static Plan propose(String file, String content,
                               List<CodeFinding> findings,
                               CodeProvenance provenance) {
        String original = content == null ? "" : content;
        Plan empty = new Plan(file == null ? "" : file, original, List.of());
        if (file == null || provenance == null || findings == null
                || original.length() > MAX_CONTENT_CHARS) {
            return empty;
        }

        List<String> lines = List.of(original.split("\\R", -1));
        List<String> cleaned = CodeLineCleaning.clean(lines, false);
        List<CodeFinding> ordered = findings.stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(CodeFinding::line)
                        .thenComparing(CodeFinding::ruleId))
                .toList();

        var changes = new ArrayList<Change>();
        changes.addAll(magicNumberChanges(original, lines, cleaned, ordered, provenance));
        changes.addAll(whyCommentChanges(lines, ordered, provenance));
        changes.addAll(returnCheckChanges(original, lines, cleaned, ordered, provenance));
        changes.sort(Comparator.comparingInt(Change::line).thenComparing(Change::ruleId));
        if (changes.size() > MAX_CHANGES) {
            changes = new ArrayList<>(changes.subList(0, MAX_CHANGES));
        }
        return new Plan(file, original, changes);
    }

    private static List<Change> magicNumberChanges(
            String content, List<String> lines, List<String> cleaned,
            List<CodeFinding> findings, CodeProvenance provenance) {
        Map<String, List<Replacement>> byLiteral = new LinkedHashMap<>();
        Map<String, Integer> firstLine = new LinkedHashMap<>();
        Set<String> seenLineLiteral = new LinkedHashSet<>();

        for (CodeFinding finding : findings) {
            if (!"HP-03".equals(finding.ruleId()) || !isAiLine(finding.line(), lines, provenance)) {
                continue;
            }
            String line = lines.get(finding.line() - 1);
            String clean = cleaned.get(finding.line() - 1);
            if (line.length() > MAX_LINE_CHARS || !eligibleLine(clean)) continue;
            String literal = firstMagicLiteral(clean);
            if (literal == null) continue;
            String key = finding.line() + ":" + literal;
            if (!seenLineLiteral.add(key)) continue;

            Matcher matcher = NUMBER.matcher(clean);
            while (matcher.find()) {
                if (!literal.equals(matcher.group())) continue;
                if (inSquareBrackets(clean, matcher.start(), matcher.end())) continue;
                if (!line.substring(matcher.start(), matcher.end()).equals(literal)) continue;
                byLiteral.computeIfAbsent(literal, ignored -> new ArrayList<>())
                        .add(new Replacement(finding.line(), matcher.start(), matcher.end(),
                                literal, "")); // name filled in below
                firstLine.putIfAbsent(literal, finding.line());
            }
        }

        int insertionLine = constantInsertionLine(lines);
        var changes = new ArrayList<Change>();
        Set<String> usedNames = new LinkedHashSet<>();
        for (Map.Entry<String, List<Replacement>> entry : byLiteral.entrySet()) {
            String literal = entry.getKey();
            String name = constantName(content, literal, usedNames);
            usedNames.add(name);
            List<Replacement> replacements = entry.getValue().stream()
                    .map(replacement -> new Replacement(replacement.line(), replacement.start(),
                            replacement.end(), replacement.before(), name))
                    .toList();
            String define = "#define " + name + " " + literal
                    + " /* TODO(why): rename this and explain why this value. */";
            boolean alreadyDefined = content.contains("#define " + name + " " + literal);
            List<Insertion> insertions = alreadyDefined
                    ? List.of() : List.of(new Insertion(insertionLine, define));
            int line = firstLine.get(literal);
            String before = lines.get(line - 1);
            String after = previewLine(before, replacements.stream()
                    .filter(replacement -> replacement.line() == line).toList());
            String preview = (alreadyDefined ? "" : "+ " + define + "\n")
                    + "- " + before.strip() + "\n+ " + after.strip()
                    + "\nRename " + name + " to say what the value means.";
            changes.add(new Change("HP-03:" + literal, "HP-03", line,
                    "HP-03 line " + line + ": name magic number " + literal,
                    preview, insertions, replacements));
        }
        return changes;
    }

    private static List<Change> whyCommentChanges(
            List<String> lines, List<CodeFinding> findings, CodeProvenance provenance) {
        var changes = new ArrayList<Change>();
        Set<Integer> seen = new LinkedHashSet<>();
        for (CodeFinding finding : findings) {
            if (!"HP-04".equals(finding.ruleId()) || !isAiLine(finding.line(), lines, provenance)
                    || !seen.add(finding.line())) {
                continue;
            }
            String line = lines.get(finding.line() - 1);
            if (line.length() > MAX_LINE_CHARS || line.isBlank()) continue;
            if (finding.line() > 1
                    && lines.get(finding.line() - 2).contains("TODO(why)")) {
                continue;
            }
            String indent = line.substring(0, line.length() - line.stripLeading().length());
            String comment = indent
                    + "/* TODO(why): explain why this is needed, not what it does. */";
            String preview = "+ " + comment.strip() + "\n  " + line.strip()
                    + "\nReplace the TODO with the real reason.";
            changes.add(new Change("HP-04:" + finding.line(), "HP-04", finding.line(),
                    "HP-04 line " + finding.line() + ": add a why-comment",
                    preview, List.of(new Insertion(finding.line(), comment)), List.of()));
        }
        return changes;
    }

    /**
     * REL-01: capture the discarded return value into a placeholder variable
     * and leave a TODO check skeleton. The finding decides the call can
     * fail; this transform only re-verifies the bare-statement shape, so a
     * stale or mismatched finding proposes nothing. The placeholder type is
     * deliberately not a real type: inventing one (or the failure handling)
     * would guess the API contract, so the skeleton does not compile until
     * the human completes it.
     */
    private static List<Change> returnCheckChanges(
            String content, List<String> lines, List<String> cleaned,
            List<CodeFinding> findings, CodeProvenance provenance) {
        var changes = new ArrayList<Change>();
        Set<Integer> seen = new LinkedHashSet<>();
        Set<String> usedNames = new LinkedHashSet<>();
        for (CodeFinding finding : findings) {
            if (!"REL-01".equals(finding.ruleId())
                    || !isAiLine(finding.line(), lines, provenance)
                    || !seen.add(finding.line())) {
                continue;
            }
            String line = lines.get(finding.line() - 1);
            String clean = cleaned.get(finding.line() - 1);
            if (line.length() > MAX_LINE_CHARS || line.contains("HUMANIZE_TODO")) continue;
            Matcher matcher = BARE_CALL.matcher(clean);
            if (!matcher.find() || !standaloneCall(clean, matcher.end() - 1)) continue;
            String indent = matcher.group(1);
            String called = matcher.group(2);
            int nameStart = matcher.start(2);
            if (!line.substring(nameStart, nameStart + called.length()).equals(called)) {
                continue;
            }
            String variable = returnVariableName(content, finding.line(), usedNames);
            usedNames.add(variable);
            String capture = "HUMANIZE_TODO_TYPE " + variable + " = ";
            List<Replacement> replacements = List.of(new Replacement(
                    finding.line(), nameStart, nameStart, "", capture));
            List<Insertion> insertions = List.of(
                    new Insertion(finding.line() + 1, indent
                            + "/* TODO(why): replace HUMANIZE_TODO_TYPE with the real"
                            + " return type, then"),
                    new Insertion(finding.line() + 1, indent
                            + "   check " + variable + " against the " + called
                            + " contract here."),
                    new Insertion(finding.line() + 1, indent
                            + "   Handle failure and partial success;"
                            + " do not repeat the call. */"));
            String after = previewLine(line, replacements);
            String preview = "- " + line.strip() + "\n+ " + after.strip()
                    + "\n+ /* TODO(why): check " + variable + " against the "
                    + called + " contract. */"
                    + "\nThe skeleton does not compile until you supply the real"
                    + " type and the check.";
            changes.add(new Change("REL-01:" + finding.line(), "REL-01", finding.line(),
                    "REL-01 line " + finding.line() + ": check the return value of "
                            + called + "(...)",
                    preview, insertions, replacements));
        }
        return changes;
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

    private static String returnVariableName(
            String content, int line, Set<String> usedNames) {
        String base = "humanize_todo_ret_" + line;
        String name = base;
        int counter = 2;
        while (usedNames.contains(name) || content.contains(name)) {
            name = base + "_" + counter++;
        }
        return name;
    }

    private static boolean isAiLine(int line, List<String> lines, CodeProvenance provenance) {
        return line >= 1 && line <= lines.size()
                && provenance.originAt(line) == CodeOrigin.AI_ACCEPTED;
    }

    private static boolean eligibleLine(String cleanedLine) {
        String stripped = cleanedLine.stripLeading();
        return !stripped.startsWith("#") && !stripped.startsWith("case ")
                && !NAMED_CONSTANT.matcher(cleanedLine).find();
    }

    private static String firstMagicLiteral(String cleanedLine) {
        Matcher matcher = NUMBER.matcher(cleanedLine);
        while (matcher.find()) {
            String literal = matcher.group();
            if (!INTEGER.matcher(literal).matches() || isZeroOrOne(literal)) continue;
            if (inSquareBrackets(cleanedLine, matcher.start(), matcher.end())) continue;
            return literal;
        }
        return null;
    }

    private static boolean isZeroOrOne(String literal) {
        try {
            String unsigned = literal.replaceAll("[uUlL]+$", "");
            long value = unsigned.toLowerCase(Locale.ROOT).startsWith("0x")
                    ? Long.parseLong(unsigned.substring(2), 16)
                    : Long.parseLong(unsigned);
            return value == 0 || value == 1;
        } catch (NumberFormatException tooLarge) {
            return false;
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

    private static String constantName(String content, String literal, Set<String> usedNames) {
        String suffix = literal.toUpperCase(Locale.ROOT)
                .replace("0X", "HEX_")
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("_+$", "");
        String base = "HUMANIZE_TODO_VALUE_" + suffix;
        String name = base;
        int counter = 2;
        while (usedNames.contains(name)
                || (content.contains(name)
                        && !content.contains("#define " + name + " " + literal))) {
            name = base + "_" + counter++;
        }
        return name;
    }

    /**
     * Insert named constants after the leading licence/comment/preprocessor
     * block, so a define does not land inside a function when the file has
     * the usual Zephyr header shape.
     */
    private static int constantInsertionLine(List<String> lines) {
        int insertion = 1;
        boolean inBlockComment = false;
        for (int i = 0; i < lines.size(); i++) {
            String stripped = lines.get(i).strip();
            if (inBlockComment) {
                insertion = i + 2;
                if (stripped.contains("*/")) inBlockComment = false;
                continue;
            }
            if (stripped.isEmpty() || stripped.startsWith("//")
                    || stripped.startsWith("#include") || stripped.startsWith("#pragma")
                    || stripped.startsWith("#ifndef") || stripped.startsWith("#define")) {
                insertion = i + 2;
                continue;
            }
            if (stripped.startsWith("/*")) {
                insertion = i + 2;
                inBlockComment = !stripped.contains("*/");
                continue;
            }
            break;
        }
        return Math.min(insertion, lines.size() + 1);
    }

    private static String previewLine(String line, List<Replacement> replacements) {
        String result = line;
        List<Replacement> sorted = replacements.stream()
                .sorted(Comparator.comparingInt(Replacement::start).reversed())
                .toList();
        for (Replacement replacement : sorted) {
            result = result.substring(0, replacement.start()) + replacement.after()
                    + result.substring(replacement.end());
        }
        return result;
    }
}
