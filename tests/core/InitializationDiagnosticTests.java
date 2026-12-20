// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;

public final class InitializationDiagnosticTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) {
        var direct = InitializationDiagnostic.Kind.REPORTED_UNINITIALIZED;
        var conditional = InitializationDiagnostic.Kind.CONDITIONAL;
        check(InitializationDiagnostic.classify("'x' is used uninitialized [-Wuninitialized]")
                .orElseThrow() == direct, "GCC direct");
        check(InitializationDiagnostic.classify("variable 'x' is uninitialized when used here [-Wuninitialized]")
                .orElseThrow() == direct, "Clang direct");
        check(InitializationDiagnostic.classify("'x' may be used uninitialized [-Wmaybe-uninitialized]")
                .orElseThrow() == conditional, "GCC conditional");
        check(InitializationDiagnostic.classify("variable 'x' is used uninitialized whenever 'if' condition is false [-Wsometimes-uninitialized]")
                .orElseThrow() == conditional, "Clang path");
        check(InitializationDiagnostic.classify("variable 'x' may be uninitialized [-Wconditional-uninitialized]")
                .orElseThrow() == conditional, "Clang conditional");
        check(InitializationDiagnostic.classify("'x' is used uninitialized [-Werror=uninitialized]")
                .orElseThrow() == direct, "GCC promoted warning");
        check(InitializationDiagnostic.classify("'x' is used uninitialized [-Wuninitialized]  ")
                .orElseThrow() == direct, "trailing spaces");
        for (String message : new String[] {null, "", "uninitialized",
                "uninitialized [-Wunused-variable]", "custom [-Wuninitialized] [-Wcpp]",
                "[-Wuninitialized]", "note [-Wuninitialized] suffix",
                "fake\nwarning [-Wuninitialized]", "fake\u001b[0m [-Wuninitialized]",
                " ".repeat(8193) + " [-Wuninitialized]"}) {
            check(InitializationDiagnostic.classify(message).isEmpty(), "refuse unsupported message");
        }
        check(InitializationDiagnostic.explanation(conditional).contains("possible"),
                "conditional warning retains uncertainty");
        var definition = CodeRuleRegistry.v1().definition("REL-03");
        check(definition.implemented() && definition.defaultSeverity() == CodeSeverity.ADVISORY,
                "catalogue build-evidence rule starts advisory");
        check(CodeRuleRegistry.v1().implementedRules().stream().noneMatch(r -> r.id().equals("REL-03")),
                "no fake source-only classifier");
        var required = CodeRuleConfigLoader.load("severity:\n  REL-03: required\n");
        check(required.warnings().isEmpty() && InitializationDiagnostic.required(required),
                "explicit required override");
        check(!InitializationDiagnostic.required(CodeRuleConfigLoader.load("")),
                "default remains advisory");
        var off = CodeRuleConfigLoader.load("off:\n  - REL-03\n");
        check(off.warnings().isEmpty() && off.isOff("REL-03"), "off configuration recognized");
        System.out.println("InitializationDiagnosticTests PASS: " + checks + " checks");
    }
}
