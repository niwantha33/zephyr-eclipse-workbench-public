// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

public final class Hp06ControlNestingTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static String nested(int depth) {
        return "void process(void) {\n" + "if (ready) {\n".repeat(depth)
                + "step();\n" + "}\n".repeat(depth) + "}\n";
    }

    private static List<CodeFinding> scan(String source, String config) {
        return CodeRuleEngine.check("src/app.c", source, CodeRuleConfigLoader.load(config))
                .findings().stream().filter(f -> f.ruleId().equals("HP-06")).toList();
    }

    public static void main(String[] args) {
        check(scan(nested(3), "").isEmpty(), "default boundary");
        var deep = scan(nested(4), "");
        check(deep.size() == 1 && deep.get(0).line() == 5, "deepest control line");
        check(deep.get(0).message().contains("depth 4 exceeds limit 3"), "exact metric");
        check(deep.get(0).severity() == CodeSeverity.ADVISORY, "advisory default");
        check(scan(nested(5), "hp06-max-nesting: 5\n").isEmpty(), "raised limit");
        check(scan(nested(2), "hp06-max-nesting: 1\n").size() == 1, "lowered limit");
        check(scan("void f(void) { if (x) { for (;;) { while (y) { switch (z) { case 0: break; } } } } }", "").size() == 1, "mixed constructs");
        check(scan("void f(void) { if (x) {} else if (y) {} else if (z) {} else {} }",
                "hp06-max-nesting: 1\n").isEmpty(), "else-if siblings");
        check(scan("void f(void) { do { if (x) { while (y) { step(); } } } while (z); }", "").isEmpty(), "do-while counted once");
        check(scan("void f(void) { if (x) { { { { { step(); } } } } } }",
                "hp06-max-nesting: 1\n").isEmpty(), "ordinary scope braces not counted");
        check(scan("void f(void) { int data[2][2] = {{0,1},{1,0}}; }",
                "hp06-max-nesting: 1\n").isEmpty(), "initializer braces not counted");
        check(scan("void f(void) {\n// if (x) { if (y) {\nconst char *s = \"if (x) {\";\n}", "").isEmpty(), "comments and literals");
        check(scan("void f(void) { if (x) if (y) if (z) step(); }", "").isEmpty(), "unbraced nesting not evaluated");
        check(scan("#if ENABLE\n" + nested(4) + "#endif", "").isEmpty(), "conditional unknown");
        check(scan(nested(4) + "{", "").isEmpty(), "malformed unknown");
        check(scan(nested(4) + " ".repeat(262144), "").isEmpty(), "bounded input");
        check(scan(nested(4), "off:\n  - HP-06\n").isEmpty(), "off override");
        check(scan(nested(4), "severity:\n  HP-06: required\n").get(0).severity()
                == CodeSeverity.REQUIRED, "required override");
        var defaults = CodeRuleConfig.defaults().readabilityLimits();
        check(defaults.maxNesting() == 3 && defaults.maxCodeLines() == 40
                && defaults.maxDecisionScore() == 10, "compatible defaults");
        var invalid = CodeRuleConfigLoader.load("hp06-max-nesting: 0\nhp01-max-code-lines: 1001\n"
                + "hp01-max-decision-score: invalid\n");
        check(invalid.warnings().size() == 3 && invalid.readabilityLimits().equals(defaults), "bad values retain defaults");
        var repeated = CodeRuleConfigLoader.load("hp06-max-nesting: 2\nhp06-max-nesting: 99999999999\n");
        check(repeated.readabilityLimits().maxNesting() == 2 && repeated.warnings().size() == 1, "last valid value");
        var small = CodeRuleConfigLoader.load("hp01-max-code-lines: 1\nhp01-max-decision-score: 100\n");
        check(CodeRuleEngine.check("src/app.c", "void f(void) {\na();\nb();\n}", small)
                .findings().stream().anyMatch(f -> f.ruleId().equals("HP-01")), "configured length");
        var decision = CodeRuleConfigLoader.load("hp01-max-decision-score: 2\n");
        check(CodeRuleEngine.check("src/app.c", nested(2), decision).findings().stream()
                .anyMatch(f -> f.ruleId().equals("HP-01")), "configured decision threshold");
        check(CodeRuleEngine.check("src/app.c", nested(4), CodeRuleConfigLoader.load("hp01-max-decision-score: 100\n"))
                .findings().stream().anyMatch(f -> f.ruleId().equals("HP-06")), "separate metrics");
        System.out.println("Hp06ControlNestingTests PASS: " + checks + " checks");
    }
}
