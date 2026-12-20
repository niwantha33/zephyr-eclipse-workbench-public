// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.DeadCodeDiagnostic;
import java.util.Map;

public final class DeadCodeDiagnosticTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) {
        var cases = Map.ofEntries(
                Map.entry("'obsolete' defined but not used [-Wunused-function]", DeadCodeDiagnostic.Kind.UNUSED_FUNCTION),
                Map.entry("unused function 'obsolete' [-Werror=unused-function]", DeadCodeDiagnostic.Kind.UNUSED_FUNCTION),
                Map.entry("unused variable 'unused' [-Wunused-variable]", DeadCodeDiagnostic.Kind.UNUSED_OBJECT),
                Map.entry("unused const variable [-Wunused-const-variable=]", DeadCodeDiagnostic.Kind.UNUSED_OBJECT),
                Map.entry("unused const variable [-Wunused-const-variable=2]", DeadCodeDiagnostic.Kind.UNUSED_OBJECT),
                Map.entry("private field 'x' is not used [-Wunused-private-field]", DeadCodeDiagnostic.Kind.UNUSED_OBJECT),
                Map.entry("unused parameter 'context' [-Wunused-parameter]", DeadCodeDiagnostic.Kind.UNUSED_PARAMETER),
                Map.entry("variable 'assigned' set but not used [-Wunused-but-set-variable]", DeadCodeDiagnostic.Kind.DEAD_STORE),
                Map.entry("parameter set but not used [-Wunused-but-set-parameter]", DeadCodeDiagnostic.Kind.DEAD_STORE),
                Map.entry("label 'cleanup' defined but not used [-Wunused-label]", DeadCodeDiagnostic.Kind.UNUSED_LABEL),
                Map.entry("code will never be executed [-Wunreachable-code]", DeadCodeDiagnostic.Kind.UNREACHABLE),
                Map.entry("return will never be executed [-Wunreachable-code-return]", DeadCodeDiagnostic.Kind.UNREACHABLE),
                Map.entry("break will never be executed [-Wunreachable-code-break]", DeadCodeDiagnostic.Kind.UNREACHABLE),
                Map.entry("loop increment never executed [-Wunreachable-code-loop-increment]", DeadCodeDiagnostic.Kind.UNREACHABLE),
                Map.entry("statement will never be executed [-Wswitch-unreachable]", DeadCodeDiagnostic.Kind.UNREACHABLE));
        cases.forEach((message, kind) -> check(DeadCodeDiagnostic.classify(message).orElseThrow() == kind, message));
        for (String message : new String[] {null, "", "unused variable", "[-Wunused-variable]",
                "unused variable [-Wunused-variable] suffix", "ignoring return value [-Wunused-result]",
                "unused value [-Wunused-value]", "unused macro [-Wunused-macros]",
                "unused warning [-Wunused]", "unused [-Wunused-const-variable=99]",
                "fake\nwarning [-Wunused-variable]", "fake\u001b[0m [-Wunused-variable]",
                " ".repeat(8193) + " [-Wunused-variable]"}) {
            check(DeadCodeDiagnostic.classify(message).isEmpty(), "unsupported or unrelated diagnostic");
        }
        check(DeadCodeDiagnostic.explanation(DeadCodeDiagnostic.Kind.UNUSED_FUNCTION).contains("linker references"), "exported and linker usage guidance");
        check(DeadCodeDiagnostic.explanation(DeadCodeDiagnostic.Kind.UNUSED_PARAMETER).contains("callback signatures"), "callback guidance");
        check(DeadCodeDiagnostic.explanation(DeadCodeDiagnostic.Kind.DEAD_STORE).contains("side effects"), "side-effect guidance");
        System.out.println("DeadCodeDiagnosticTests PASS: " + checks + " checks");
    }
}
