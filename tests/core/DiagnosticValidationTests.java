// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.DeadCodeDiagnostic;
import io.github.niwantha33.zew.core.ResourceLifetimeDiagnostic;
import java.util.List;
import java.util.function.Function;
import java.util.Optional;

public final class DiagnosticValidationTests {
    private static int checks;
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }
    private static void exercise(Function<String, ? extends Optional<?>> classify, String option) {
        for (String prefix : List.of("  ", "\t ", "\u2003 ", "fake\u2028warning", "fake\u2029warning",
                "fake\u0085warning", "fake\u009bwarning", "fake\nwarning", "fake\rwarning", "fake\u001bwarning")) {
            check(classify.apply(prefix + " [" + option + "]").isEmpty(), "invalid diagnostic body");
        }
        check(classify.apply("compiler message [" + option + "]").isPresent(), "normal message");
        check(classify.apply("  compiler message [" + option + "] \t").isPresent(), "indent and trailing whitespace");
        check(classify.apply("variable ‘value’ [" + option + "]").isPresent(), "Unicode compiler quotes");
        check(classify.apply("compiler\tmessage [" + option + "]").isPresent(), "ordinary horizontal tab");
    }
    public static void main(String[] args) {
        exercise(ResourceLifetimeDiagnostic::classify, "-Wanalyzer-malloc-leak");
        exercise(DeadCodeDiagnostic::classify, "-Wunused-variable");
        System.out.println("DiagnosticValidationTests PASS: " + checks + " checks");
    }
}
