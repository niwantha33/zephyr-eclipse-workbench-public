// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Flash-time sign-off advisory: counts over gate verdicts and the
 * plain, honest wording shown before flashing. Advisory only — the
 * summary never blocks and never claims authenticated approval.
 */
public final class CodeSignoffAdvisoryTests {
    private static int checks;

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static CodeSignoffGate.RangeVerdict range(CodeSignoffGate.RangeStatus status) {
        return new CodeSignoffGate.RangeVerdict(2, 3, "chatgpt", status,
                status == CodeSignoffGate.RangeStatus.UNSIGNED ? "" : "niwantha",
                status == CodeSignoffGate.RangeStatus.UNPROVEN ? 1 : 0);
    }

    private static CodeSignoffGate.Verdict verdict(String file,
                                                   CodeSignoffGate.RangeStatus... statuses) {
        var ranges = new ArrayList<CodeSignoffGate.RangeVerdict>();
        for (var status : statuses) ranges.add(range(status));
        boolean blocked = ranges.stream()
                .anyMatch(r -> r.status() != CodeSignoffGate.RangeStatus.SIGNED);
        return new CodeSignoffGate.Verdict(file, blocked, ranges, "");
    }

    public static void main(String[] args) {
        // Nothing to report: no verdicts, null list, all signed.
        var none = CodeSignoffAdvisory.summarize(List.of(), 0);
        check(!none.needsAttention() && none.message().isEmpty(),
                "no AI-written code means no advisory");
        var nullList = CodeSignoffAdvisory.summarize(null, 0);
        check(!nullList.needsAttention() && nullList.filesChecked() == 0,
                "a null verdict list reads as nothing to report");
        var signed = CodeSignoffAdvisory.summarize(List.of(
                verdict("src/a.c", CodeSignoffGate.RangeStatus.SIGNED)), 0);
        check(!signed.needsAttention() && signed.signed() == 1 && signed.message().isEmpty(),
                "all signed means no advisory dialog");

        // Unsigned and unproven are counted separately, files named once.
        var mixed = CodeSignoffAdvisory.summarize(List.of(
                verdict("src/a.c", CodeSignoffGate.RangeStatus.UNSIGNED,
                        CodeSignoffGate.RangeStatus.UNSIGNED,
                        CodeSignoffGate.RangeStatus.SIGNED),
                verdict("src/b.c", CodeSignoffGate.RangeStatus.UNPROVEN),
                verdict("src/c.c", CodeSignoffGate.RangeStatus.SIGNED)), 0);
        check(mixed.needsAttention() && mixed.filesChecked() == 3 && mixed.aiRanges() == 5,
                "mixed verdicts are counted across files");
        check(mixed.unsigned() == 2 && mixed.unproven() == 1 && mixed.signed() == 2,
                "unsigned, unproven and signed stay separate");
        check(mixed.attentionFiles().equals(List.of("src/a.c", "src/b.c"))
                        && mixed.attentionFileTotal() == 2,
                "only files needing attention are named, once each");
        String message = mixed.message();
        check(message.contains("2 AI-written ranges have no sign-off yet"),
                "message counts unsigned ranges in plain words");
        check(message.contains("1 signed AI-written range has a required check open again"),
                "message counts unproven ranges in plain words");
        check(message.contains("src/a.c") && message.contains("src/b.c")
                        && !message.contains("src/c.c"),
                "message names attention files only");
        check(message.contains("not yet reviewed here, not bad code"),
                "unsigned is explained honestly, not as bad code");
        check(message.contains("local record only, not authenticated approval"),
                "message never claims authenticated approval");
        check(message.endsWith("Flash anyway?"),
                "message leaves the choice with the human");

        // Singular wording.
        var one = CodeSignoffAdvisory.summarize(List.of(
                verdict("src/a.c", CodeSignoffGate.RangeStatus.UNSIGNED)), 0);
        check(one.message().contains("1 AI-written range has no sign-off yet"),
                "one unsigned range reads singular");

        // Unchecked files surface instead of silently passing.
        var unchecked = CodeSignoffAdvisory.summarize(List.of(), 2);
        check(unchecked.needsAttention()
                        && unchecked.message().contains("2 files with AI-written code could not be checked"),
                "unchecked files are reported, never treated as signed");
        var negative = CodeSignoffAdvisory.summarize(List.of(), -3);
        check(!negative.needsAttention() && negative.uncheckedFiles() == 0,
                "a negative unchecked count reads as zero");

        // Null verdicts inside the list are skipped.
        var withNull = new ArrayList<CodeSignoffGate.Verdict>();
        withNull.add(null);
        withNull.add(verdict("src/a.c", CodeSignoffGate.RangeStatus.UNSIGNED));
        var skipped = CodeSignoffAdvisory.summarize(withNull, 0);
        check(skipped.filesChecked() == 1 && skipped.unsigned() == 1,
                "null verdicts are skipped");

        // Bounds: verdicts past MAX_FILES are not counted, and the
        // named-file list is capped with an honest "and N more".
        var many = new ArrayList<CodeSignoffGate.Verdict>();
        for (int i = 0; i < CodeSignoffAdvisory.MAX_FILES + 25; i++) {
            many.add(verdict("src/f" + i + ".c", CodeSignoffGate.RangeStatus.UNSIGNED));
        }
        var bounded = CodeSignoffAdvisory.summarize(many, 0);
        check(bounded.filesChecked() == CodeSignoffAdvisory.MAX_FILES
                        && bounded.unsigned() == CodeSignoffAdvisory.MAX_FILES,
                "counting stops at MAX_FILES verdicts");
        check(bounded.attentionFiles().size() == CodeSignoffAdvisory.MAX_LISTED_FILES
                        && bounded.attentionFileTotal() == CodeSignoffAdvisory.MAX_FILES,
                "named files are capped, total stays honest");
        check(bounded.message().contains("and "
                        + (CodeSignoffAdvisory.MAX_FILES - CodeSignoffAdvisory.MAX_LISTED_FILES)
                        + " more"),
                "message says how many more files need attention");

        System.out.println("CodeSignoffAdvisoryTests: " + checks + " checks passed");
    }
}
