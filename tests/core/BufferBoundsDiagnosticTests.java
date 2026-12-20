// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import java.util.Map;

public final class BufferBoundsDiagnosticTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) {
        var cases = Map.ofEntries(
                Map.entry("'memcpy' forming offset [4, 7] is out of the bounds [0, 4] of object 'dst' [-Warray-bounds=]", BufferBoundsDiagnostic.Kind.BOUNDS),
                Map.entry("array index 4 is past the end of the array [-Warray-bounds]", BufferBoundsDiagnostic.Kind.BOUNDS),
                Map.entry("invalid pointer arithmetic [-Warray-bounds-pointer-arithmetic]", BufferBoundsDiagnostic.Kind.BOUNDS),
                Map.entry("'memcpy' specified bound exceeds maximum object size [-Wstringop-overflow=]", BufferBoundsDiagnostic.Kind.COPY_OVERFLOW),
                Map.entry("writing 8 bytes into a region of size 4 [-Werror=stringop-overflow=]", BufferBoundsDiagnostic.Kind.COPY_OVERFLOW),
                Map.entry("reading 8 bytes from a region of size 4 [-Wstringop-overread]", BufferBoundsDiagnostic.Kind.COPY_OVERREAD),
                Map.entry("output may be truncated [-Wstringop-truncation]", BufferBoundsDiagnostic.Kind.TRUNCATION),
                Map.entry("argument to sizeof in memcpy is a pointer [-Wsizeof-pointer-memaccess]", BufferBoundsDiagnostic.Kind.SIZEOF_LENGTH),
                Map.entry("sizeof on array function parameter returns pointer size [-Wsizeof-array-argument]", BufferBoundsDiagnostic.Kind.SIZEOF_LENGTH),
                Map.entry("'memcpy' will always overflow; destination buffer has size 4, but size argument is 8 [-Wfortify-source]", BufferBoundsDiagnostic.Kind.FORTIFIED_BOUNDS));
        cases.forEach((message, kind) -> check(BufferBoundsDiagnostic.classify(message).orElseThrow() == kind, message));
        for (String message : new String[] {null, "", "buffer overflow", "[-Warray-bounds]",
                "overflow [-Warray-bounds] suffix", "format string is not a literal [-Wfortify-source]",
                "conversion may change sign [-Wsign-conversion]", "integer overflow [-Woverflow]",
                "unused variable [-Wunused-variable]", "fake\nwarning [-Warray-bounds]",
                "fake\u001b[0m [-Warray-bounds]", " ".repeat(8193) + " [-Warray-bounds]"}) {
            check(BufferBoundsDiagnostic.classify(message).isEmpty(), "unsupported or unrelated diagnostic");
        }
        check(BufferBoundsDiagnostic.explanation(BufferBoundsDiagnostic.Kind.SIZEOF_LENGTH).contains("element count"),
                "pointer and element-count distinction");
        var definition = CodeRuleRegistry.v1().definition("REL-04");
        check(definition.implemented() && definition.defaultSeverity() == CodeSeverity.ADVISORY,
                "catalogue build-evidence rule starts advisory");
        check(CodeRuleRegistry.v1().implementedRules().stream().noneMatch(r -> r.id().equals("REL-04")),
                "source-only engine does not claim semantic coverage");
        var required = CodeRuleConfigLoader.load("severity:\n  REL-04: required\n");
        check(required.warnings().isEmpty() && BufferBoundsDiagnostic.required(required), "required override");
        check(!BufferBoundsDiagnostic.required(CodeRuleConfigLoader.load("")), "default remains advisory");
        var off = CodeRuleConfigLoader.load("off:\n  - REL-04\n");
        check(off.warnings().isEmpty() && off.isOff("REL-04"), "off configuration recognized");
        System.out.println("BufferBoundsDiagnosticTests PASS: " + checks + " checks");
    }
}
