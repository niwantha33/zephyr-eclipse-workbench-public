// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;

public final class CommentSecurityBoundaryTests {
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static void check(boolean value, String label) {
        checks++;
        if (!value) failures.add(label);
    }
    private static List<CodeFinding> scan(CodeRule rule, String source) {
        return rule.check("app.c", List.of(source.split("\\R", -1)));
    }
    private static List<CodeFinding> unsafe(String body) {
        return scan(new R03UnsafeApiRule(), "void process(void) {\n" + body + "\n}\n");
    }
    public static void main(String[] args) {
        var comment = new Hp04CommentRationaleRule();
        for (String source : List.of("%:if 0\ncount++; // increment count\n%:endif",
                "  %: if 0\nk_busy_wait(1);\n  %: endif",
                "%:ifdef FEATURE\nkey = irq_lock();\n%:endif",
                "#define JOIN(a,b) a %:%: b\ncount++; // increment count")) {
            check(scan(comment, source).isEmpty(), "HP-04 unsupported alternate directive");
        }
        check(scan(comment, "#if 0\ncount++; // increment count\n#endif").isEmpty(), "HP-04 ordinary conditional");
        var redundant = scan(comment, "// Increment count.\ncount++;");
        check(redundant.size() == 1 && redundant.get(0).line() == 2
                && redundant.get(0).severity() == CodeSeverity.ADVISORY, "HP-04 normal finding");
        check(scan(comment, "k_busy_wait(1);").size() == 1, "HP-04 timing rationale");
        check(scan(comment, "k_busy_wait(1); // board settling time").isEmpty(), "HP-04 rationale supplied");
        check(scan(comment, "count++; ///< increment count").isEmpty(), "HP-04 documentation");
        check(scan(comment, "/* unclosed\ncount++; // increment count").isEmpty(), "HP-04 malformed comment");

        var secret = new R02SecretRule();
        for (String source : List.of("const char *password = \"fixture-only\";",
                "const char password[] = \"fixture-only\";",
                "const char token[32] = \"fixture-only\";",
                "const char *password = \"a\\\"fixture-only\";",
                "const char *password = \"\\n\\n\\n\\n\";",
                "const char *password = \"a\\\\fixture-only\";",
                "const char *password = \"x\"; const char *token = \"fixture-only\";",
                "const char *key = \"-----BEGIN PRIVATE KEY-----\";",
                "const char *header = \"Bearer SYNTHETIC_12345\";")) {
            var result = scan(secret, source);
            check(result.size() == 1 && result.get(0).severity() == CodeSeverity.REQUIRED,
                    "R-02 synthetic candidate");
            check(result.stream().noneMatch(f -> f.message().contains("fixture-only")
                    || f.fix().contains("fixture-only") || f.message().contains("SYNTHETIC_12345")),
                    "R-02 redaction");
        }
        for (String source : List.of("const char *password;", "const char *password = \"short\";",
                "const char password[] = \"short\";", "const char *password = lookup();",
                "// password = \"fixture-only\";", "/* token[32] = \"fixture-only\"; */",
                "const char *label = \"fixture-only\";", "password == \"fixture-only\";",
                "const char *password = \"" + "x".repeat(100000))) {
            check(scan(secret, source).isEmpty(), "R-02 noncandidate or incomplete literal");
        }
        var found = scan(secret, "// fixture\nconst char token[] = \"fixture-only\";");
        check(found.size() == 1 && found.get(0).line() == 2 && found.get(0).ruleId().equals("R-02"), "R-02 location");
        check(scan(secret, "const char *token = \"" + "x".repeat(100000) + "\";").size() == 1,
                "R-02 long literal");

        check(UnsafeApiPolicy.VERSION.equals("1.0") && UnsafeApiPolicy.ENTRIES.size() == 9, "R-03 unchanged policy");
        for (String api : UnsafeApiPolicy.ENTRIES.keySet()) {
            var result = unsafe(api + "(arg);");
            check(result.size() == 1 && result.get(0).line() == 2
                    && result.get(0).severity() == CodeSeverity.ADVISORY && !result.get(0).fix().isBlank(),
                    "R-03 exact policy name and guidance: " + api);
        }
        for (String source : List.of("std::sprintf(dst, fmt);", "if (strcpy(dst, src)) { handle(); }", "sprintf(\n dst, fmt);")) {
            check(unsafe(source).size() == 1, "R-03 supported call shape");
        }
        for (String source : List.of("obj.strcpy(src); ptr->strcat(src); custom::sprintf(dst, fmt);",
                "snprintf(dst, cap, fmt); memcpy(dst, src, len);", "my_strcpy(dst, src);",
                "// strcpy(dst, src);\nconst char *s = \"gets(buf)\";", "#if X\nstrcpy(dst, src);\n#endif",
                "strcpy(dst, src", "const char *s = R\"(raw)\"; strcpy(dst, src);")) {
            check(unsafe(source).isEmpty(), "R-03 existing scope");
        }
        check(unsafe("strcpy(dst, src); ".repeat(600)).size() == 512, "R-03 finding cap");
        check(unsafe("sprintf(dst, fmt);").get(0).fix().contains("greater than or equal"), "R-03 truncation guidance");
        check(unsafe("atoi(input);").get(0).fix().contains("errno"), "R-03 conversion guidance");
        check(unsafe("strtok(data, sep);").get(0).fix().contains("per-parser"), "R-03 state guidance");
        if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
        System.out.println("CommentSecurityBoundaryTests PASS: " + checks + " checks");
    }
}
