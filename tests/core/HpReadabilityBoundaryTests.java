// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class HpReadabilityBoundaryTests {
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static final List<CodeRule> RULES = List.of(new Hp01FunctionComplexityRule(),
            new Hp02MeaningfulNameRule(), new Hp06ControlNestingRule());
    private static final String DEEP = "void foo(void) {\n"
            + "if (a) { if (b) { if (c) { if (d) { step(); } } } }\n"
            + "if (a) {} if (a) {} if (a) {} if (a) {} if (a) {} if (a) {}\n}\n";
    private static void check(boolean value, String label) {
        checks++;
        if (!value) failures.add(label);
    }
    private static List<CodeFinding> scan(CodeRule rule, String source) {
        return rule.check("src/app.c", List.of(source.split("\\R", -1)));
    }
    public static void main(String[] args) {
        for (var rule : RULES) {
            var active = scan(rule, DEEP);
            check(active.size() == 1, rule.id() + " active finding");
            check(active.size() == 1 && active.get(0).severity() == CodeSeverity.ADVISORY
                    && active.get(0).line() == (rule.id().equals("HP-06") ? 2 : 1), rule.id() + " severity/location");
            check(scan(rule, "#if 0\n" + DEEP + "#endif\n").isEmpty(), rule.id() + " ordinary conditional");
            for (String source : List.of("%:if 0\n" + DEEP + "%:endif\n",
                    "  %: if 0\n" + DEEP + "  %: endif\n",
                    "%:ifdef FEATURE\n" + DEEP + "%:endif\n",
                    "#define JOIN(a,b) a %:%: b\n" + DEEP,
                    "%:define FEATURE 1\n" + DEEP)) {
                check(scan(rule, source).isEmpty(), rule.id() + " alternate directive unsupported");
            }
            check(scan(rule, "void update_sensor(void) { step(); }").isEmpty(), rule.id() + " ordinary function");
            check(scan(rule, "/*\n" + DEEP + "*/").isEmpty(), rule.id() + " comment");
        }
        check(CodeAssuranceInputStatus.partial("%:if 0\n" + DEEP + "%:endif\n"), "alternate directive partial coverage");
        check(CodeAssuranceInputStatus.partial("%:define FEATURE 1"), "alternate macro partial coverage");
        check(!CodeAssuranceInputStatus.partial(DEEP), "ordinary source observation");
        check(CodeFunctionStructure.parse(List.of("void f(void) {")) == null, "unbalanced function structure");
        var config = new CodeRuleConfig(1, Map.of(), Set.of(), List.of(), Set.of("foo"), Set.of("vendor"),
                new CodeRuleConfig.ReadabilityLimits(100, 100, 16));
        for (var rule : RULES) {
            check(rule.check("src/app.c", List.of(DEEP.split("\\R", -1)), null, config).isEmpty(),
                    rule.id() + " explicit project configuration retained");
        }
        check(new Hp02MeaningfulNameRule().check("vendor/app.c", List.of("int dummy;"), null, config).isEmpty(),
                "directory exclusion retained");
        check(new Hp02MeaningfulNameRule().check("vendor2/app.c", List.of("int dummy;"), null, config).size() == 1,
                "directory boundary retained");
        if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
        System.out.println("HpReadabilityBoundaryTests PASS: " + checks + " checks");
    }
}
