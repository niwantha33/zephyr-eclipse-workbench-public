// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

public final class Hp02MeaningfulNameTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static List<CodeFinding> scan(String file, String source, String config) {
        return CodeRuleEngine.check(file, source, CodeRuleConfigLoader.load(config))
                .findings().stream().filter(f -> f.ruleId().equals("HP-02")).toList();
    }

    private static List<CodeFinding> scan(String source) { return scan("src/app.c", source, ""); }

    public static void main(String[] args) {
        var findings = scan("int foo;\nuint32_t tmp1 = 0;\nstatic void func2(void) {}\n");
        check(findings.size() == 3 && findings.get(2).line() == 3, "placeholder declarations");
        check(findings.get(0).severity() == CodeSeverity.ADVISORY
                && findings.get(0).message().contains("'foo'"), "advisory with name");
        check(scan("static const char *bar = 0;\nunsigned long var_2;\nstruct device *dummy;\n").size() == 3, "typed declarations");
        check(scan("static void func1(void)\n{\n}\n").size() == 1, "next-line brace");
        check(scan("void foo(void);\nfoo();\nfoo = 0;").isEmpty(), "prototype and use not classified");
        check(scan("int i;\nint x;\nint y;\nint ret;\nsize_t len;\nuint32_t reg;\nint tmp;\nint temp;\nint ADC;\nint rx_count;\n").isEmpty(), "embedded vocabulary");
        check(scan("int foo_count;\nint value_mv;\nint temp_c;\nvoid read_sensor(void) {}").isEmpty(), "meaningful names");
        check(scan("// int foo;\n/* int bar; */\nconst char *note = \"int foo;\";").isEmpty(), "comments and literals");
        check(scan("#define foo 1\n#if CONFIG_X\nint foo;\n#else\nint bar;\n#endif\nint baz;").size() == 1, "conditional unknown");
        check(scan("#if CONFIG_X\nint foo;").isEmpty(), "unbalanced conditional");
        check(scan(" ".repeat(4097) + "int foo;").isEmpty(), "line bound");
        check(scan("int foo;\n" + "\n".repeat(262144)).isEmpty(), "file bound");
        check(scan("const char *s = R\"(raw)\";\nint foo;").isEmpty(), "raw string unsupported");
        var allowed = scan("src/app.c", "int foo;\nint bar;\n", "hp02-allow:\n  - foo\n");
        check(allowed.size() == 1 && allowed.get(0).message().contains("'bar'"), "exact exception");
        check(scan("generated/app.c", "int foo;", "hp02-exclude:\n  - generated\n").isEmpty(), "directory scope");
        check(scan("generated2/app.c", "int foo;", "hp02-exclude:\n  - generated\n").size() == 1, "not substring");
        check(scan("third_party/lib/app.c", "int foo;", "hp02-exclude:\n  - third_party/lib\n").isEmpty(), "nested path");
        check(scan("src/app.c", "int foo;", "hp02-allow:\n  - f*\n").size() == 1, "wildcard rejected");
        var invalid = CodeRuleConfigLoader.load("hp02-allow:\n  - f*\nhp02-exclude:\n  - ../src\n  - /src\n  - src/*\n");
        check(invalid.warnings().size() == 4 && invalid.hp02AllowedNames().isEmpty()
                && invalid.hp02ExcludedDirectories().isEmpty(), "invalid scopes warned");
        check(scan("src/app.c", "int foo;", "severity:\n  HP-02: required\n").get(0)
                .severity() == CodeSeverity.REQUIRED, "required override");
        check(scan("src/app.c", "int foo;", "off:\n  - HP-02\n").isEmpty(), "off override");
        var capped = CodeRuleConfigLoader.load("hp02-allow:\n" + java.util.stream.IntStream.range(0, 130)
                .mapToObj(i -> "  - name" + i + "\n").collect(java.util.stream.Collectors.joining()));
        check(capped.hp02AllowedNames().size() == 128 && capped.warnings().size() == 2, "exception cap");
        check(CodeRuleEngine.check("generated/app.c", "int foo;\nspi_transfer(buf, len);",
                CodeRuleConfigLoader.load("hp02-exclude:\n  - generated\n")).findings().stream()
                .anyMatch(f -> f.ruleId().equals("REL-01")), "scope does not disable reliability");
        System.out.println("Hp02MeaningfulNameTests PASS: " + checks + " checks");
    }
}
