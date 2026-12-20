// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Explain it back": the one question the IDE asks a human before
 * accepting a sign-off on AI-written code. Pure logic — the editor only
 * shows what this class writes and records the answer.
 *
 * <p>How the question is chosen: the most significant rule finding in
 * the range — the first REQUIRED finding, else the first finding at
 * all — decides the question, so the human is asked about the riskiest
 * thing in the code they are about to own. A range with no findings
 * gets a generic question about what the code does. Each question is
 * phrased about the code in front of them (the function that can fail,
 * the number that needs a name, the credential that should not be
 * there), never as a test of general knowledge.</p>
 *
 * <p>Be honest about what this is: the question proves the human
 * looked at the code and thought about it — it is not a quiz. There is
 * no automated grading of the answer and there never will be: a
 * machine cannot judge whether a human understood the code. Any
 * non-empty answer counts. What the sign-off records is that a named
 * human read the range, answered in their own words, and took
 * responsibility for it.</p>
 */
public final class CodeExplainBack {
    private static final Pattern QUOTED_CALL = Pattern.compile(
            "'([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");
    private static final Pattern QUOTED_TEXT = Pattern.compile("'([^']+)'");

    private CodeExplainBack() {}

    /**
     * The question for a range, from its most significant finding: the
     * first REQUIRED finding, else the first finding, else the generic
     * question. The findings are expected in engine order (line, then
     * rule ID), but any order works — REQUIRED still wins.
     */
    public static String questionFor(List<CodeFinding> findings) {
        if (findings == null || findings.isEmpty()) return genericQuestion();
        for (CodeFinding finding : findings) {
            if (finding != null && finding.severity() == CodeSeverity.REQUIRED) {
                return questionFor(finding);
            }
        }
        for (CodeFinding finding : findings) {
            if (finding != null) return questionFor(finding);
        }
        return genericQuestion();
    }

    /** The question for one finding. Never returns null or blank. */
    public static String questionFor(CodeFinding finding) {
        if (finding == null) return genericQuestion();
        switch (finding.ruleId()) {
            case "REL-01": {
                Matcher call = QUOTED_CALL.matcher(finding.message());
                if (call.find()) {
                    return "What happens if " + call.group(1) + " fails here?";
                }
                break;
            }
            case "HP-03": {
                Matcher literal = QUOTED_TEXT.matcher(finding.message());
                if (literal.find()) {
                    return "What does the number " + literal.group(1) + " mean here?";
                }
                break;
            }
            case "R-02":
                return "Where does this credential come from, and where should it live instead?";
            case "R-04":
                return "Was this code typed, pasted, or accepted from AI — and is the label right?";
            default:
                break;
        }
        return switch (finding.pack()) {
            case "RELIABILITY" -> "If this code fails at run time, what happens next?";
            case "RESPONSIBLE" -> "What goes wrong if this code is used as it is?";
            default -> genericQuestion();
        };
    }

    /** The question when a range has no findings: what the code does, in their words. */
    public static String genericQuestion() {
        return "In one line, what does this code do?";
    }

    /**
     * An answer counts when it is non-empty after trimming. There is no
     * grading: a short honest answer ("it retries, then reports -EIO")
     * is worth more than a long one copied from the code.
     */
    public static boolean acceptsAnswer(String answer) {
        return answer != null && !answer.trim().isEmpty();
    }
}
