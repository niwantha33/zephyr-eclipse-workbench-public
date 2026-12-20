// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Sign-off model, gate verdicts, and explain-back questions. No Eclipse
 * runtime is used: the gate is pure logic, and the editor only shows its
 * verdict and records the answers.
 */
public final class CodeSignoffTests {
    private static int checks;

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static CodeRuleEngine.Report reportWith(CodeFinding... findings) {
        return new CodeRuleEngine.Report("src/sensor.c", List.of(findings), List.of());
    }

    private static CodeFinding finding(String ruleId, String pack, CodeSeverity severity,
                                       int line, String message) {
        return new CodeFinding(ruleId, pack, severity, "src/sensor.c", line, message, "Fix it.");
    }

    private static CodeFinding rel01(int line) {
        return finding("REL-01", "RELIABILITY", CodeSeverity.REQUIRED, line,
                "Return value of 'spi_transfer(...)' is discarded — a failed "
                + "transfer looks like success.");
    }

    private static CodeFinding hp03(int line) {
        return finding("HP-03", "HUMAN-PATTERN", CodeSeverity.ADVISORY, line,
                "Magic number '8000000' — give it a name and say why this value.");
    }

    private static List<String> fileLines() {
        return List.of(
                "int init(void) {",
                "    spi_init(3, 8000000);",
                "    spi_transfer(buf, 2);",
                "    return 0;",
                "}");
    }

    private static CodeProvenance aiProvenance() {
        var provenance = CodeProvenance.empty();
        provenance.recordAiAccepted(2, 3, "chatgpt");
        return provenance;
    }

    public static void main(String[] args) {
        // Content hash: same lines, same hash; different content, different hash.
        var lines = fileLines();
        String hash = CodeSignoff.contentHash(lines, 2, 3);
        check(hash.length() == CodeSignoff.HASH_CHARS && hash.matches("[0-9a-f]+"),
                "a content hash is 16 lower-case hex characters");
        check(CodeSignoff.contentHash(lines, 2, 3).equals(hash)
                        && !CodeSignoff.contentHash(lines, 2, 2).equals(hash)
                        && !CodeSignoff.contentHash(lines, 3, 3).equals(hash)
                        && CodeSignoff.contentHash(lines, 9, 9)
                                .equals(CodeSignoff.contentHash(lines, 9, 9)),
                "the hash is deterministic and changes with the range or its content");

        // Signing: a valid sign-off is recorded and reads back.
        var signoff = CodeSignoff.empty();
        check(signoff.sign(2, 3, lines, "niwantha",
                        "What happens if spi_transfer fails here?",
                        "It retries twice, then reports -EIO.")
                        && signoff.records().size() == 1
                        && signoff.records().get(0).signer().equals("niwantha")
                        && signoff.records().get(0).question()
                                .equals("What happens if spi_transfer fails here?")
                        && signoff.records().get(0).answer()
                                .equals("It retries twice, then reports -EIO.")
                        && signoff.isSigned(2, 3, lines),
                "a valid sign-off is recorded and reads back as signed");

        // Signing validation: bad input records nothing.
        check(!signoff.sign(2, 3, lines, "niwantha", "What does this do?", "")
                        && !signoff.sign(2, 3, lines, "niwantha", "What does this do?", "   ")
                        && !signoff.sign(2, 3, lines, "   ", "What does this do?", "It works.")
                        && !signoff.sign(2, 3, lines, "niwantha", "   ", "It works.")
                        && !signoff.sign(2, 3, null, "niwantha", "What does this do?", "It works.")
                        && !signoff.sign(0, 3, lines, "niwantha", "What does this do?", "It works.")
                        && !signoff.sign(2, 9, lines, "niwantha", "What does this do?", "It works.")
                        && signoff.records().size() == 1,
                "a blank answer, blank signer, blank question or bad range signs nothing");

        // Re-signing the same range replaces the old record.
        check(signoff.sign(2, 3, lines, "niwantha", "What does this code do?",
                        "It starts the sensor.")
                        && signoff.records().size() == 1
                        && signoff.records().get(0).answer().equals("It starts the sensor.")
                        && signoff.isSigned(2, 3, lines),
                "signing the same range again replaces the old record");

        // A sign-off goes stale when the content changes.
        var edited = List.of(
                "int init(void) {",
                "    spi_init(3, 8000000);",
                "    spi_transfer(buf, 4);",
                "    return 0;",
                "}");
        check(!signoff.isSigned(2, 3, edited),
                "editing a signed line invalidates the sign-off");

        // A sign-off goes stale when the lines move.
        var shifted = List.of(
                "/* header */",
                "int init(void) {",
                "    spi_init(3, 8000000);",
                "    spi_transfer(buf, 2);",
                "    return 0;",
                "}");
        check(!signoff.isSigned(2, 3, shifted) && !signoff.isSigned(3, 4, shifted),
                "inserting lines above a signed range invalidates the sign-off");

        // Record cap: a file stops taking sign-offs at the cap.
        var many = new ArrayList<String>();
        for (int i = 0; i < 150; i++) many.add("int x" + i + ";");
        var capped = CodeSignoff.empty();
        boolean allButLast = true;
        for (int i = 1; i <= 100; i++) {
            allButLast &= capped.sign(i, i, many, "niwantha", "What does this do?", "Line " + i + ".");
        }
        check(allButLast && capped.records().size() == 100
                        && !capped.sign(101, 101, many, "niwantha", "What does this do?", "Line 101.")
                        && capped.records().size() == 100,
                "a file stops taking sign-offs at the record cap");

        // Gate: no AI-written code means nothing to sign off.
        var typed = CodeProvenance.empty();
        typed.recordTyped(1, 5);
        var noAi = CodeSignoffGate.check("src/sensor.c", lines, typed,
                CodeSignoff.empty(), reportWith());
        check(!noAi.blocked() && noAi.ranges().isEmpty()
                        && noAi.summary().contains("nothing to sign off"),
                "a file with no AI-written code passes with nothing to sign off");
        var noProvenance = CodeSignoffGate.check("src/sensor.c", lines, null,
                CodeSignoff.empty(), reportWith());
        check(!noProvenance.blocked() && !noProvenance.note().isEmpty(),
                "no provenance at all passes with a note, like R-04 reports nothing");

        // Gate: an unsigned AI range blocks.
        var unsigned = CodeSignoffGate.check("src/sensor.c", lines, aiProvenance(),
                CodeSignoff.empty(), reportWith());
        check(unsigned.blocked() && unsigned.ranges().size() == 1
                        && unsigned.ranges().get(0).status() == CodeSignoffGate.RangeStatus.UNSIGNED
                        && unsigned.unsignedCount() == 1
                        && unsigned.summary().contains("BLOCKED")
                        && unsigned.summary().contains("UNSIGNED"),
                "an unsigned AI-written range blocks the gate");

        // Gate: signed with no required findings passes.
        var signed = CodeSignoff.empty();
        signed.sign(2, 3, lines, "niwantha", "What happens if spi_transfer fails here?",
                "It retries twice, then reports -EIO.");
        var passed = CodeSignoffGate.check("src/sensor.c", lines, aiProvenance(),
                signed, reportWith());
        check(!passed.blocked()
                        && passed.ranges().get(0).status() == CodeSignoffGate.RangeStatus.SIGNED
                        && passed.ranges().get(0).signer().equals("niwantha")
                        && passed.summary().contains("PASS")
                        && passed.summary().contains("signed off"),
                "a signed AI range with no required findings passes");

        // Gate: a signed range with a required finding inside it is unproven.
        var unproven = CodeSignoffGate.check("src/sensor.c", lines, aiProvenance(),
                signed, reportWith(rel01(3)));
        check(unproven.blocked()
                        && unproven.ranges().get(0).status() == CodeSignoffGate.RangeStatus.UNPROVEN
                        && unproven.ranges().get(0).openRequiredFindings() == 1
                        && unproven.unprovenCount() == 1
                        && unproven.summary().contains("UNPROVEN"),
                "a signed range with a required finding inside it is unproven and blocks");

        // Gate: findings outside the range, and advisory findings inside it, do not unprove.
        var outside = CodeSignoffGate.check("src/sensor.c", lines, aiProvenance(),
                signed, reportWith(rel01(5)));
        check(!outside.blocked()
                        && outside.ranges().get(0).status() == CodeSignoffGate.RangeStatus.SIGNED,
                "a required finding outside the signed range does not unprove it");
        var advisory = CodeSignoffGate.check("src/sensor.c", lines, aiProvenance(),
                signed, reportWith(hp03(2)));
        check(!advisory.blocked()
                        && advisory.ranges().get(0).status() == CodeSignoffGate.RangeStatus.SIGNED,
                "an advisory finding inside a signed range does not unprove it");

        // Gate: a hand edit reclassifies the lines, so there is nothing to gate.
        var editedProvenance = aiProvenance();
        editedProvenance.recordTyped(2, 3);
        var retyped = CodeSignoffGate.check("src/sensor.c", lines, editedProvenance,
                signed, reportWith());
        check(!retyped.blocked() && retyped.ranges().isEmpty(),
                "hand-editing an AI range reclassifies it to typed, so the gate has nothing to do");

        // Explain it back: the question follows the riskiest finding.
        check(CodeExplainBack.questionFor(List.of(rel01(3)))
                        .equals("What happens if spi_transfer fails here?"),
                "REL-01 asks what happens if the call fails");
        check(CodeExplainBack.questionFor(List.of(hp03(2)))
                        .equals("What does the number 8000000 mean here?"),
                "HP-03 asks what the magic number means");
        check(CodeExplainBack.questionFor(List.of(finding("R-02", "RESPONSIBLE",
                                CodeSeverity.REQUIRED, 2, "Possible embedded secret.")))
                        .contains("credential"),
                "R-02 asks where the credential comes from");
        check(CodeExplainBack.questionFor(List.of(finding("R-04", "RESPONSIBLE",
                                CodeSeverity.ADVISORY, 2, "Origin unknown.")))
                        .contains("typed, pasted"),
                "R-04 asks how the code arrived");
        check(CodeExplainBack.questionFor(List.of()).equals("In one line, what does this code do?")
                        && CodeExplainBack.questionFor((CodeFinding) null)
                                .equals("In one line, what does this code do?"),
                "a range with no findings gets the generic question");
        check(CodeExplainBack.questionFor(List.of(hp03(2), rel01(3)))
                        .equals("What happens if spi_transfer fails here?"),
                "a required finding wins over an advisory one for the question");
        check(CodeExplainBack.acceptsAnswer("It retries twice.")
                        && !CodeExplainBack.acceptsAnswer("")
                        && !CodeExplainBack.acceptsAnswer("   ")
                        && !CodeExplainBack.acceptsAnswer(null),
                "any non-empty answer counts; a blank one does not");

        System.out.println("CodeSignoffTests: " + checks + " checks passed");
    }
}
