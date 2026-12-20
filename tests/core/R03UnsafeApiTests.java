// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

public final class R03UnsafeApiTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static List<CodeFinding> scan(String body) {
        return new R03UnsafeApiRule().check("app.c",
                List.of(("void process(void) {\n" + body + "\n}\n").split("\\R", -1)));
    }

    public static void main(String[] args) {
        check(UnsafeApiPolicy.VERSION.equals("1.0") && UnsafeApiPolicy.ENTRIES.size() == 9, "policy version");
        for (String api : UnsafeApiPolicy.ENTRIES.keySet()) {
            var findings = scan(api + "(arg);");
            check(findings.size() == 1 && findings.get(0).line() == 2, "candidate " + api);
            check(findings.get(0).message().contains(api + "(...)")
                    && !findings.get(0).fix().isBlank(), "guidance " + api);
        }
        var format = scan("sprintf(\n    dst, format, value);").get(0);
        check(format.fix().contains("snprintf") && format.fix().contains("greater than or equal"), "format capacity check");
        check(scan("atoi(input);").get(0).fix().contains("errno"), "numeric error check");
        check(scan("strtok(data, sep);").get(0).fix().contains("per-parser"), "state guidance");
        check(scan("if (strcpy(dst, src)) { handle(); }").size() == 1, "nested expression");
        check(scan("std::sprintf(dst, fmt);").size() == 1, "std qualification");
        check(scan("custom::sprintf(dst, fmt); object.strcpy(src); ptr->strcat(src);").isEmpty(), "unrelated qualified/member names");
        check(scan("my_strcpy(dst, src); strcpy_checked(dst, src);").isEmpty(), "exact identifiers");
        check(scan("snprintf(dst, cap, fmt); memcpy(dst, src, len); strncpy(dst, src, cap);").isEmpty(), "bounded APIs not banned");
        check(scan("// strcpy(dst, src);\n/* sprintf(dst, fmt); */\nconst char *s = \"gets(buf)\";").isEmpty(), "comments and literals");
        check(scan("strcpy(dst, src").isEmpty(), "malformed delimiters");
        check(scan("#if ENABLE\nstrcpy(dst, src);\n#endif").isEmpty(), "conditional unknown");
        check(scan(" ".repeat(262144) + "strcpy(dst, src);").isEmpty(), "file bound");
        check(scan("const char *s = R\"(raw)\"; strcpy(dst, src);").isEmpty(), "raw literal unknown");
        check(scan("strcpy(dst, src); ".repeat(600)).size() == 512, "finding cap");
        String source = "void process(void) { strcpy(dst, src); }";
        var config = CodeRuleConfigLoader.load("severity:\n  R-03: required\n");
        check(config.warnings().isEmpty() && CodeRuleEngine.check("app.c", source, config)
                .errors().stream().anyMatch(f -> f.ruleId().equals("R-03")), "required override");
        var off = CodeRuleConfigLoader.load("off:\n  - R-03\n");
        check(CodeRuleEngine.check("app.c", source, off).findings().stream()
                .noneMatch(f -> f.ruleId().equals("R-03")), "off override");
        check(scan("strcpy(dst, src);").get(0).severity() == CodeSeverity.ADVISORY, "compatible advisory default");
        System.out.println("R03UnsafeApiTests PASS: " + checks + " checks");
    }
}
