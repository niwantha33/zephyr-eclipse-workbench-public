// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.InitializationDiagnostic;
import io.github.niwantha33.zew.core.BufferBoundsDiagnostic;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

public final class DiagnosticInitializationBoundsValidationTests {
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
        exercise(InitializationDiagnostic::classify, "-Wuninitialized");
        exercise(BufferBoundsDiagnostic::classify, "-Warray-bounds");
        check(InitializationDiagnostic.classify("conditional [-Wsometimes-uninitialized]").orElseThrow()
                == InitializationDiagnostic.Kind.CONDITIONAL, "conditional uncertainty preserved");
        check(BufferBoundsDiagnostic.classify("out of bounds [-Warray-bounds=]").orElseThrow()
                == BufferBoundsDiagnostic.Kind.BOUNDS, "GCC suffix preserved");
        check(BufferBoundsDiagnostic.classify("format is not a literal [-Wfortify-source]").isEmpty(), "unrelated fortify warning");
        check(BufferBoundsDiagnostic.classify("buffer overflow [-Wfortify-source]").orElseThrow()
                == BufferBoundsDiagnostic.Kind.FORTIFIED_BOUNDS, "fortified bounds warning");
        System.out.println("DiagnosticInitializationBoundsValidationTests PASS: " + checks + " checks");
    }
}
