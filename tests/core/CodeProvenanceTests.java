// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;

/**
 * Provenance model, edit classification, labels, and R-04. No Eclipse
 * runtime is used: the model is pure logic, and the editor only feeds it
 * edit events.
 */
public final class CodeProvenanceTests {
    private static int checks;

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static void rejects(Runnable run, String message) {
        try {
            run.run();
        } catch (IllegalArgumentException expected) {
            checks++;
            return;
        }
        throw new AssertionError(message);
    }

    public static void main(String[] args) {
        // Empty provenance: every line is unknown, never guessed.
        var empty = CodeProvenance.empty();
        check(empty.isEmpty() && empty.originAt(1) == CodeOrigin.UNKNOWN
                        && empty.originAt(0) == CodeOrigin.UNKNOWN
                        && empty.originAt(-3) == CodeOrigin.UNKNOWN
                        && empty.sourceAt(1).isEmpty() && !empty.hasAiAccepted(1, 10),
                "empty provenance reads every line as unknown origin");

        // Recording origins, and adjacent same-origin ranges merge.
        var provenance = CodeProvenance.empty();
        provenance.recordTyped(2, 4);
        provenance.recordAiAccepted(5, 7, "chatgpt");
        check(provenance.originAt(1) == CodeOrigin.UNKNOWN
                        && provenance.originAt(2) == CodeOrigin.TYPED
                        && provenance.originAt(4) == CodeOrigin.TYPED
                        && provenance.originAt(5) == CodeOrigin.AI_ACCEPTED
                        && provenance.originAt(7) == CodeOrigin.AI_ACCEPTED
                        && provenance.originAt(8) == CodeOrigin.UNKNOWN,
                "recorded origins read back per line");
        check(provenance.sourceAt(6).equals("chatgpt") && provenance.sourceAt(3).isEmpty(),
                "the AI source is recorded only on AI-accepted lines");
        check(provenance.hasAiAccepted(1, 10) && !provenance.hasAiAccepted(1, 4)
                        && !provenance.hasAiAccepted(8, 20),
                "AI-accepted detection covers only its ranges");
        provenance.recordTyped(1, 1);
        check(provenance.ranges().size() == 2
                        && provenance.ranges().get(0).firstLine() == 1
                        && provenance.ranges().get(0).lastLine() == 4,
                "typing next to a typed range merges; the AI range stays separate");

        // Inserting lines above shifts the ranges below.
        var shifted = CodeProvenance.empty();
        shifted.recordTyped(5, 7);
        shifted.applyEdit(2, 1, 3, CodeOrigin.TYPED, "");
        check(shifted.originAt(8) == CodeOrigin.TYPED
                        && shifted.originAt(10) == CodeOrigin.TYPED
                        && shifted.originAt(5) == CodeOrigin.UNKNOWN,
                "a 3-line insertion above shifts recorded lines down by 3");

        // Deleting lines above shifts the ranges below.
        var deleted = CodeProvenance.empty();
        deleted.recordTyped(5, 7);
        deleted.applyEdit(2, 3, 0, CodeOrigin.TYPED, "");
        check(deleted.originAt(3) == CodeOrigin.TYPED
                        && deleted.originAt(5) == CodeOrigin.TYPED
                        && deleted.originAt(6) == CodeOrigin.UNKNOWN,
                "deleting 2 lines above shifts recorded lines up by 2");

        // A hand edit reclassifies exactly the lines it touched.
        var edited = CodeProvenance.empty();
        edited.recordAiAccepted(5, 7, "chatgpt");
        edited.applyEdit(6, 6, 1, CodeOrigin.TYPED, "");
        check(edited.originAt(5) == CodeOrigin.AI_ACCEPTED
                        && edited.originAt(6) == CodeOrigin.TYPED
                        && edited.originAt(7) == CodeOrigin.AI_ACCEPTED,
                "editing one AI line reclassifies only that line to typed");

        // An edit spanning a range clips it: head and tail survive.
        var clipped = CodeProvenance.empty();
        clipped.recordTyped(10, 20);
        clipped.applyEdit(15, 16, 1, CodeOrigin.AI_ACCEPTED, "x");
        check(clipped.originAt(14) == CodeOrigin.TYPED
                        && clipped.originAt(15) == CodeOrigin.AI_ACCEPTED
                        && clipped.originAt(16) == CodeOrigin.TYPED
                        && clipped.originAt(19) == CodeOrigin.TYPED
                        && clipped.originAt(20) == CodeOrigin.UNKNOWN,
                "a 2-line edit replaced by 1 line clips the old range around it");

        // Range cap: non-adjacent ranges stop being recorded past the cap.
        var capped = CodeProvenance.empty();
        for (int line = 1; line <= 1200; line += 2) capped.recordTyped(line, line);
        check(capped.ranges().size() == CodeProvenance.MAX_RANGES_PER_FILE,
                "ranges stop at the per-file cap, got " + capped.ranges().size());

        // Rebuilding from stored ranges drops overlaps.
        var rebuilt = CodeProvenance.fromRanges(java.util.List.of(
                new CodeProvenance.Range(1, 5, CodeOrigin.TYPED, ""),
                new CodeProvenance.Range(3, 7, CodeOrigin.TYPED, "")));
        check(rebuilt.ranges().size() == 1 && rebuilt.ranges().get(0).lastLine() == 5,
                "an overlapping stored range is dropped, not merged over");
        check(CodeProvenance.fromRanges(null).isEmpty(),
                "null stored ranges rebuild to empty provenance");

        // AI source names are cleaned: one line, at most 64 characters.
        var sourced = CodeProvenance.empty();
        sourced.recordAiAccepted(1, 1, "chatgpt\nv2\tbeta");
        check(sourced.sourceAt(1).equals("chatgpt v2 beta"),
                "newlines and tabs are stripped from the AI source name");
        sourced.recordAiAccepted(2, 2, "x".repeat(100));
        check(sourced.sourceAt(2).length() == 64,
                "an over-long AI source name is cut to 64 characters");
        sourced.recordAiAccepted(3, 3, null);
        check(sourced.sourceAt(3).isEmpty(), "a null AI source reads as empty");

        // Edit classification: typing, pasting, Enter, deletion.
        var typed = CodeProvenanceEdit.classify(5, 0, "foo", "");
        check(typed.firstLine() == 5 && typed.lastLine() == 4 && typed.newLineCount() == 0
                        && typed.origin() == CodeOrigin.TYPED && typed.markTouchedLine(),
                "a pure single-line insertion is typed and marks its line as touched");
        var pasted = CodeProvenanceEdit.classify(5, 1, "a\nb\nc", "old");
        check(pasted.newLineCount() == 3 && pasted.origin() == CodeOrigin.PASTED
                        && !pasted.markTouchedLine(),
                "replacing one line with three lines of content is a paste");
        var replaced = CodeProvenanceEdit.classify(5, 1, "foo", "old");
        check(replaced.newLineCount() == 1 && replaced.origin() == CodeOrigin.TYPED,
                "replacing one line with one line is typed");
        var removed = CodeProvenanceEdit.classify(5, 2, "", "a\nb\n");
        check(removed.newLineCount() == 0 && removed.origin() == CodeOrigin.TYPED
                        && removed.markTouchedLine(),
                "deleting two lines leaves no new lines but marks the surviving line");
        var enter = CodeProvenanceEdit.classify(5, 0, "\n", "");
        check(enter.newLineCount() == 1 && enter.origin() == CodeOrigin.TYPED,
                "pressing Enter is typing, not a paste");
        var oneLinePaste = CodeProvenanceEdit.classify(5, 0, "foo\n", "");
        check(oneLinePaste.origin() == CodeOrigin.TYPED,
                "a one-line paste reads as typed — the honest v1 limit");
        check(CodeProvenanceEdit.newlineCount("a\nb\n") == 2
                        && CodeProvenanceEdit.newlineCount("") == 0
                        && CodeProvenanceEdit.newlineCount(null) == 0,
                "newline counting counts line breaks only");
        check(CodeProvenanceEdit.contentLines("a\n\nb") == 2
                        && CodeProvenanceEdit.contentLines("  \n  ") == 0,
                "content lines ignore blank lines");
        rejects(() -> CodeProvenanceEdit.classify(0, 0, "", ""),
                "a 0-based first line is rejected");

        // Labels: plain words, never an accusation.
        var labelled = CodeProvenance.empty();
        labelled.recordAiAccepted(2, 3, "chatgpt");
        labelled.recordTyped(5, 5);
        labelled.recordTyped(7, 7);
        // Line 7 typed separately above is really a paste in the story; re-mark it.
        labelled.applyEdit(7, 7, 1, CodeOrigin.PASTED, "");
        check(CodeProvenanceLabels.labelFor(labelled, 2).equals("AI-written (chatgpt)")
                        && CodeProvenanceLabels.labelFor(labelled, 5).equals("typed")
                        && CodeProvenanceLabels.labelFor(labelled, 7).equals("pasted")
                        && CodeProvenanceLabels.labelFor(labelled, 1).equals("unknown origin")
                        && CodeProvenanceLabels.labelFor(null, 1).equals("unknown origin"),
                "each origin has a plain label, unknown stays unknown");
        check(CodeProvenanceLabels.summaryFor(labelled, 8)
                        .equals("2 lines AI-written, 1 line typed, 1 line pasted, "
                                + "4 lines unknown origin."),
                "the file summary counts each origin, got: "
                        + CodeProvenanceLabels.summaryFor(labelled, 8));
        check(CodeProvenanceLabels.summaryFor(null, 5).equals("5 lines, unknown origin.")
                        && CodeProvenanceLabels.summaryFor(null, 1).equals("1 line, unknown origin."),
                "no provenance at all summarises as unknown origin");

        // R-04 through the engine: labelled code passes, unknown lines are
        // reported as unknown origin — informational, never an accusation.
        // No trailing newline: the engine splits on line breaks, and a
        // trailing break would read as one more empty line.
        String nineLines = lines(9);
        var mixed = CodeProvenance.empty();
        mixed.recordTyped(1, 3);
        mixed.recordAiAccepted(4, 5, "chatgpt");
        mixed.recordTyped(9, 9);
        var mixedReport = CodeRuleEngine.check("spi.c", nineLines,
                CodeRuleConfig.defaults(), CodeRuleRegistry.v1(), mixed);
        check(mixedReport.findings().size() == 1
                        && mixedReport.findings().get(0).ruleId().equals("R-04")
                        && mixedReport.findings().get(0).line() == 6
                        && mixedReport.findings().get(0).severity() == CodeSeverity.ADVISORY
                        && mixedReport.findings().get(0).message().contains("6-8")
                        && !mixedReport.findings().get(0).message().toLowerCase()
                                .contains("ai-written code"),
                "unknown lines 6-8 get one advisory R-04 finding, not an AI accusation");
        var labelledReport = CodeRuleEngine.check("spi.c", nineLines,
                CodeRuleConfig.defaults(), CodeRuleRegistry.v1(), labelledAll(nineLines));
        check(labelledReport.findings().isEmpty(),
                "fully labelled code gets no R-04 findings");
        var noDataReport = CodeRuleEngine.check("spi.c", nineLines);
        check(noDataReport.findings().isEmpty(),
                "with no provenance supplied at all, R-04 reports nothing");
        var emptyDataReport = CodeRuleEngine.check("spi.c", nineLines,
                CodeRuleConfig.defaults(), CodeRuleRegistry.v1(), CodeProvenance.empty());
        check(emptyDataReport.findings().size() == 1
                        && emptyDataReport.findings().get(0).line() == 1
                        && emptyDataReport.findings().get(0).message().contains("1-9"),
                "empty provenance means the whole file is one unknown range");
        var offReport = CodeRuleEngine.check("spi.c", nineLines,
                CodeRuleConfigLoader.load("version: 1\noff:\n  - R-04\n"),
                CodeRuleRegistry.v1(), mixed);
        check(offReport.findings().isEmpty(), "turning R-04 off hides its findings");
        var requiredReport = CodeRuleEngine.check("spi.c", nineLines,
                CodeRuleConfigLoader.load("version: 1\nseverity:\n  R-04: required\n"),
                CodeRuleRegistry.v1(), mixed);
        check(requiredReport.findings().get(0).severity() == CodeSeverity.REQUIRED,
                "a team can raise R-04 to Required in its config");

        // R-04 findings are capped per file (the cap is 50).
        var manyProvenance = CodeProvenance.empty();
        for (int line = 2; line <= 110; line += 2) manyProvenance.recordTyped(line, line);
        var cappedReport = CodeRuleEngine.check("spi.c", lines(111),
                CodeRuleConfig.defaults(), CodeRuleRegistry.v1(), manyProvenance);
        check(cappedReport.findings().size() == 50,
                "R-04 findings stop at the per-file cap, got " + cappedReport.findings().size());

        // The registry now lists R-04 as implemented and Advisory.
        var definition = CodeRuleRegistry.v1().definition("R-04");
        check(definition != null && definition.implemented()
                        && definition.defaultSeverity() == CodeSeverity.ADVISORY,
                "R-04 is implemented and starts Advisory");
        check(CodeRuleRegistry.v1().implementedRules().stream()
                        .anyMatch(rule -> rule.id().equals("R-04")),
                "R-04 runs in the engine's implemented rules");

        System.out.println("CodeProvenanceTests PASS: " + checks + " checks");
    }

    /** N lines of harmless code, joined without a trailing newline. */
    private static String lines(int count) {
        return String.join("\n", java.util.Collections.nCopies(count, "int a;"));
    }

    private static CodeProvenance labelledAll(String content) {
        int lines = content.split("\\R", -1).length;
        var provenance = CodeProvenance.empty();
        provenance.recordTyped(1, lines);
        return provenance;
    }
}
