// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

public final class CodeAssuranceInputStatusTests {
    private static int checks;
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
    public static void main(String[] args) {
        for (String source : new String[] {
                "void f(void) { int a[2] = {0, 1}; }", "void f() { std::sprintf(dst, fmt); }",
                "// unmatched {\nint x;", "/* {\n] */\nint x;", "const char *s = \"[}\";",
                "char c = '\\'';", "void f(void) {\r\nstep();\r\n}", ""}) {
            check(!CodeAssuranceInputStatus.partial(source), "ordinary lexical input");
        }
        for (String source : new String[] {
                "#if ENABLE\nvoid f(void) {}\n#endif", "#include <zephyr/kernel.h>",
                "#define F \\\nstep()", "const char *s = R\"(raw)\";", "int a<:2:>;",
                "int a??(2??);", "/* unclosed", "const char *s = \"unclosed",
                "char c = '\\", "void f(void) {", "int a[(]);", "int x; }",
                "int x;\u0000", " ".repeat(4097)}) {
            check(CodeAssuranceInputStatus.partial(source), "unsupported or malformed lexical input");
        }
        check(CodeAssuranceInputStatus.observation("int x;", 0, 512).equals("lexical-observation"), "normal observation");
        check(CodeAssuranceInputStatus.observation("#if X\n#endif", 0, 512).equals("partial-observation"), "partial observation");
        check(CodeAssuranceInputStatus.observation("int x;", 512, 512).equals("truncated"), "exact cap is uncertain");
        check(CodeAssuranceInputStatus.observation("#if X\n#endif", 512, 512).equals("truncated"), "cap takes precedence");
        System.out.println("CodeAssuranceInputStatusTests PASS: " + checks + " checks");
    }
}
