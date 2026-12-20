// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

public final class Hp01FunctionComplexityTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static List<CodeFinding> scan(String source) {
        return new Hp01FunctionComplexityRule().check("app.c", List.of(source.split("\\R", -1)));
    }

    public static void main(String[] args) {
        String longBody = "    sample();\n".repeat(41);
        String longFunction = "static void sample_all(void)\n{\n" + longBody + "}\n";
        var size = scan(longFunction);
        check(size.size() == 1 && size.get(0).line() == 1, "long function at declaration");
        check(size.get(0).message().contains("41 code lines") && size.get(0).message().contains("decision score 1"), "exact metrics");
        check(size.get(0).ruleId().equals("HP-01") && size.get(0).severity() == CodeSeverity.ADVISORY, "rule identity");
        check(scan("void f(void) {\n" + "step();\n".repeat(40) + "}").isEmpty(), "size boundary");
        check(scan("void f(void) {\n" + "if (ready) step();\n".repeat(9) + "}").isEmpty(), "decision boundary");
        var complex = scan("void f(void) {\n" + "if (ready && valid) step();\n".repeat(5) + "}");
        check(complex.size() == 1 && complex.get(0).message().contains("decision score 11"), "logical conditions");
        check(scan("void f(void) { " + "if (ready) step(); ".repeat(10) + "}").size() == 1, "compact complex function");
        check(scan("void f(void) {\n" + "// if (a && b) { ? }\n".repeat(60) + "return;\n}").isEmpty(), "comments excluded");
        check(scan("void f(void) { const char *s = \"" + "if && ? { } ".repeat(20) + "\"; }").isEmpty(), "literal excluded");
        check(scan("void f(void) {\n" + "\n".repeat(60) + "return;\n}").isEmpty(), "blank lines excluded");
        check(scan("void f(void) {\n" + "{\n}\n".repeat(50) + "}").isEmpty(), "brace-only lines excluded");
        check(scan("void a(void) { step(); }\n" + longFunction + "void b(void) { step(); }").size() == 1, "separate functions");
        check(scan("void f(void);\nstruct S { int field; };").isEmpty(), "prototype and struct");
        check(scan("namespace n { " + longFunction + " }").isEmpty(), "unsupported namespace");
        check(scan("#if OPTION\n" + longFunction + "#endif\n").isEmpty(), "conditional compilation unknown");
        check(scan(longFunction + "{").isEmpty(), "malformed input");
        check(scan(longFunction + " ".repeat(262144)).isEmpty(), "bounded input");
        check(scan("void f(void) { const char *s = R\"(raw)\"; }\n" + longFunction).isEmpty(), "raw literal unsupported");
        var required = CodeRuleConfigLoader.load("severity:\n  HP-01: required\n");
        check(required.warnings().isEmpty() && CodeRuleEngine.check("app.c", longFunction, required)
                .errors().stream().anyMatch(f -> f.ruleId().equals("HP-01")), "required override");
        var off = CodeRuleConfigLoader.load("off:\n  - HP-01\n");
        check(CodeRuleEngine.check("app.c", longFunction, off).findings().stream()
                .noneMatch(f -> f.ruleId().equals("HP-01")), "off override");
        System.out.println("Hp01FunctionComplexityTests PASS: " + checks + " checks");
    }
}
