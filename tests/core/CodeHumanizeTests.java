// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import java.util.List;
import java.util.Set;

/**
 * Humanize coaching transforms: previewable, selectable, AI-lines only.
 * No Eclipse runtime and no model call are used.
 */
public final class CodeHumanizeTests {
    private static int checks;

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static CodeFinding finding(String ruleId, int line) {
        return new CodeFinding(ruleId, "HUMAN-PATTERN", CodeSeverity.ADVISORY,
                "src/sensor.c", line, "Finding.", "Fix it.");
    }

    private static CodeProvenance ai(int first, int last) {
        var provenance = CodeProvenance.empty();
        provenance.recordAiAccepted(first, last, "test-assistant");
        return provenance;
    }

    public static void main(String[] args) {
        String content = "// SPDX-License-Identifier: Apache-2.0\n"
                + "#include <zephyr/kernel.h>\n"
                + "\n"
                + "int init(void) {\n"
                + "    spi_init(3, 8000000);\n"
                + "    k_sleep(K_MSEC(500));\n"
                + "    return 0;\n"
                + "}\n";
        var findings = List.of(finding("HP-03", 5), finding("HP-04", 6));

        // HP-03 and HP-04 on AI-written lines become selectable changes.
        var plan = CodeHumanize.propose("src/sensor.c", content, findings, ai(5, 6));
        check(plan.changes().size() == 2
                        && plan.changes().get(0).ruleId().equals("HP-03")
                        && plan.changes().get(1).ruleId().equals("HP-04"),
                "AI-written HP-03 and HP-04 findings become Humanize changes");
        check(plan.preview(Set.of("HP-03:3")).contains("HUMANIZE_TODO_VALUE_3")
                        && plan.preview(Set.of("HP-03:3")).contains("TODO(why)"),
                "the preview names the placeholder and asks for the reason");

        // Applying all selected changes inserts the define after includes,
        // replaces the literal, and inserts the why-comment placeholder.
        String all = plan.apply(Set.of("HP-03:3", "HP-04:6")).orElseThrow();
        check(all.contains("#include <zephyr/kernel.h>\n\n"
                        + "#define HUMANIZE_TODO_VALUE_3 3")
                        && all.contains("spi_init(HUMANIZE_TODO_VALUE_3, 8000000);")
                        && all.contains("TODO(why): explain why this is needed")
                        && all.indexOf("TODO(why): explain")
                                < all.indexOf("k_sleep(K_MSEC(500));"),
                "selected changes apply together in original coordinates");

        // Rejecting a change leaves that part untouched.
        String onlyComment = plan.apply(Set.of("HP-04:6")).orElseThrow();
        check(!onlyComment.contains("HUMANIZE_TODO_VALUE_3")
                        && onlyComment.contains("spi_init(3, 8000000);")
                        && onlyComment.contains("TODO(why): explain"),
                "per-change rejection is honoured");
        check(plan.apply(Set.of()).isEmpty()
                        && plan.apply(Set.of("HP-03:missing")).isEmpty(),
                "no selection applies nothing");

        // The same literal on two AI-written finding lines shares one define.
        String repeated = "#include <zephyr/kernel.h>\n"
                + "int a(void) { return delay(250); }\n"
                + "int b(void) { return delay(250); }\n";
        var repeatedPlan = CodeHumanize.propose("src/sensor.c", repeated,
                List.of(finding("HP-03", 2), finding("HP-03", 3)), ai(2, 3));
        String repeatedApplied = repeatedPlan.apply(Set.of("HP-03:250")).orElseThrow();
        check(repeatedPlan.changes().size() == 1
                        && repeatedApplied.split("HUMANIZE_TODO_VALUE_250", -1).length == 4,
                "one literal gets one define and every selected use is renamed");

        // Provenance is never guessed: unknown, typed and pasted lines pass.
        check(CodeHumanize.propose("src/sensor.c", content, findings,
                        CodeProvenance.empty()).isEmpty(),
                "unknown-origin lines get no Humanize proposal");
        var typed = CodeProvenance.empty();
        typed.recordTyped(5, 6);
        check(CodeHumanize.propose("src/sensor.c", content, findings, typed).isEmpty(),
                "typed lines get no Humanize proposal");
        var pasted = CodeProvenance.empty();
        pasted.recordPasted(5, 6);
        check(CodeHumanize.propose("src/sensor.c", content, findings, pasted).isEmpty(),
                "pasted lines get no Humanize proposal");
        check(CodeHumanize.propose("src/sensor.c", content, findings, null).isEmpty(),
                "missing provenance fails closed");

        // Other rules are not silently transformed. In particular, HP-05
        // dead-code evidence never becomes an automatic deletion, and
        // HP-01/HP-06 restructuring is not safely mechanical.
        check(CodeHumanize.propose("src/sensor.c", content,
                        List.of(finding("HP-05", 5), finding("HP-01", 5),
                                finding("HP-06", 5)), ai(5, 6)).isEmpty(),
                "unsupported rules, including dead code, are not rewritten");

        // REL-01: a discarded fallible return becomes a TODO check skeleton.
        // No type or failure handling is invented.
        String transfer = "#include <zephyr/kernel.h>\n"
                + "int init(void) {\n"
                + "    spi_transfer(dev, &cfg);\n"
                + "    return 0;\n"
                + "}\n";
        var relPlan = CodeHumanize.propose("src/sensor.c", transfer,
                List.of(finding("REL-01", 3), finding("REL-01", 3)), ai(3, 3));
        check(relPlan.changes().size() == 1
                        && relPlan.changes().get(0).ruleId().equals("REL-01"),
                "duplicate REL-01 findings become one skeleton change");
        check(relPlan.preview(Set.of("REL-01:3")).contains("HUMANIZE_TODO_TYPE")
                        && relPlan.preview(Set.of("REL-01:3"))
                                .contains("does not compile until"),
                "the preview says the skeleton needs the human to complete it");
        String relApplied = relPlan.apply(Set.of("REL-01:3")).orElseThrow();
        check(relApplied.contains(
                        "    HUMANIZE_TODO_TYPE humanize_todo_ret_3 = spi_transfer(dev, &cfg);\n")
                        && relApplied.contains("TODO(why): replace HUMANIZE_TODO_TYPE")
                        && relApplied.contains("check humanize_todo_ret_3 against the"
                                + " spi_transfer contract")
                        && relApplied.indexOf("spi_transfer(dev, &cfg);")
                                < relApplied.indexOf("TODO(why): replace"),
                "the skeleton captures the value and leaves the check to the human");
        check(relPlan.apply(Set.of()).isEmpty(),
                "rejecting the skeleton leaves the call untouched");

        // The finding decides fallibility, but the bare-statement shape is
        // re-verified: an already-checked call proposes nothing.
        String checked = "int init(void) {\n"
                + "    int ret = spi_transfer(dev, &cfg);\n"
                + "    return ret;\n"
                + "}\n";
        check(CodeHumanize.propose("src/sensor.c", checked,
                        List.of(finding("REL-01", 2)), ai(2, 2)).isEmpty(),
                "an already-captured return value gets no skeleton");
        var relTyped = CodeProvenance.empty();
        relTyped.recordTyped(3, 3);
        check(CodeHumanize.propose("src/sensor.c", transfer,
                        List.of(finding("REL-01", 3)), relTyped).isEmpty(),
                "typed lines get no REL-01 skeleton");

        // A colliding placeholder variable name gets a fresh suffix.
        String retCollision = "int humanize_todo_ret_3;\n"
                + "int init(void) {\n"
                + "    spi_write(dev, buf);\n"
                + "}\n";
        var retCollisionPlan = CodeHumanize.propose("src/sensor.c", retCollision,
                List.of(finding("REL-01", 3)), ai(3, 3));
        check(retCollisionPlan.preview(Set.of("REL-01:3"))
                        .contains("humanize_todo_ret_3_2"),
                "a colliding placeholder variable gets a fresh suffix");

        // Strings and comments are not code: a number there is left alone.
        String words = "const char *note = \"delay 500\"; /* delay 500 */\n";
        check(CodeHumanize.propose("src/sensor.c", words,
                        List.of(finding("HP-03", 1)), ai(1, 1)).isEmpty(),
                "numbers in strings and comments are not transformed");

        // Existing placeholder name with a different value is not reused.
        String collision = "#define HUMANIZE_TODO_VALUE_3 9\n"
                + "int init(void) { return mode(3); }\n";
        var collisionPlan = CodeHumanize.propose("src/sensor.c", collision,
                List.of(finding("HP-03", 2)), ai(2, 2));
        check(collisionPlan.preview(Set.of("HP-03:3"))
                        .contains("HUMANIZE_TODO_VALUE_3_2"),
                "a colliding placeholder name gets a fresh suffix");

        // Bounds fail closed instead of producing an unreviewable plan.
        String oversized = "x".repeat(CodeHumanize.MAX_CONTENT_CHARS + 1);
        check(CodeHumanize.propose("src/sensor.c", oversized, findings, ai(5, 6)).isEmpty(),
                "oversized content gets no Humanize proposal");
        check(CodeHumanize.propose("src/sensor.c", content,
                        List.of(finding("HP-03", 999)), ai(5, 6)).isEmpty(),
                "out-of-range findings are ignored");

        // CRLF files stay CRLF after a selected change.
        String crlf = content.replace("\n", "\r\n");
        String crlfApplied = CodeHumanize.propose("src/sensor.c", crlf, findings, ai(5, 6))
                .apply(Set.of("HP-04:6")).orElseThrow();
        check(crlfApplied.contains("\r\n") && !crlfApplied.replace("\r\n", "").contains("\n"),
                "CRLF line endings are preserved");

        System.out.println("CodeHumanizeTests: " + checks + " checks passed");
    }
}
