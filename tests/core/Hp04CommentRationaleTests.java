// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

public final class Hp04CommentRationaleTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static List<CodeFinding> scan(String source) {
        return new Hp04CommentRationaleRule().check("app.c", List.of(source.split("\\R", -1)));
    }

    public static void main(String[] args) {
        var redundant = scan("// Increment count.\ncount++;\n");
        check(redundant.size() == 1 && redundant.get(0).line() == 2, "preceding paraphrase");
        check(redundant.get(0).ruleId().equals("HP-04")
                && redundant.get(0).severity() == CodeSeverity.ADVISORY, "identity and severity");
        check(scan("count--; // Decrement count").size() == 1, "trailing paraphrase");
        check(scan("count = 0; // Set count to 0").size() == 1, "zero assignment");
        check(scan("return 0; // return 0;").size() == 1, "exact echo");
        check(scan("count++; // Increment count to track failed transfers").isEmpty(), "additional context");
        check(scan("count++; // Increment other").isEmpty(), "different identifier");
        check(scan("count++; // Increment COUNT").isEmpty(), "case-sensitive identifier");
        check(scan("count++;\nreturn 0;").isEmpty(), "ordinary uncommented code");
        check(scan("unsigned int key = irq_lock();").size() == 1, "irq rationale hint");
        check(scan("k_busy_wait(SETTLE_US);").size() == 1, "busy wait rationale hint");
        check(scan("// Protect the shared index until both words are updated.\nkey = irq_lock();").isEmpty(), "preceding rationale");
        check(scan("k_busy_wait(SETTLE_US); // ADC reference needs settling time").isEmpty(), "trailing rationale");
        check(scan("/* Hardware requires a settling delay.\n * See board timing.\n */\nk_busy_wait(SETTLE_US);").isEmpty(), "block comment presence");
        check(scan("// Timing note\n\nk_busy_wait(SETTLE_US);").size() == 1, "nonadjacent note not counted");
        check(scan("const char *s = \"// Increment count\";\ncount++;").isEmpty(), "literal not comment");
        check(scan("/* // Increment count */\ncount++;").isEmpty(), "line comment inside block ignored");
        check(scan("count++; ///< increment count").isEmpty(), "documentation comment preserved");
        check(scan("#define WAIT k_busy_wait(SETTLE_US)\n#if X\nk_busy_wait(SETTLE_US);\n#endif").isEmpty(), "macro and conditional unknown");
        check(scan("#if X\ncount++; // increment count").isEmpty(), "unbalanced conditional");
        check(scan("/* unclosed\ncount++; // increment count").isEmpty(), "unclosed block");
        check(scan("const char *s = \"unclosed\ncount++; // increment count").isEmpty(), "unclosed literal");
        check(scan(" ".repeat(4097) + "k_busy_wait(1);").isEmpty(), "line bound");
        check(scan("\n".repeat(262144) + "k_busy_wait(1);").isEmpty(), "file bound");
        check(scan("const char *s = R\"(raw)\";\nk_busy_wait(1);").isEmpty(), "raw literal unsupported");
        var required = CodeRuleConfigLoader.load("severity:\n  HP-04: required\n");
        check(required.warnings().isEmpty() && CodeRuleEngine.check("app.c", "count++; // increment count", required)
                .errors().stream().anyMatch(f -> f.ruleId().equals("HP-04")), "required override");
        var off = CodeRuleConfigLoader.load("off:\n  - HP-04\n");
        check(CodeRuleEngine.check("app.c", "count++; // increment count", off).findings().stream()
                .noneMatch(f -> f.ruleId().equals("HP-04")), "off override");
        System.out.println("Hp04CommentRationaleTests PASS: " + checks + " checks");
    }
}
