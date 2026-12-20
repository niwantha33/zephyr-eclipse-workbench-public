// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.ResourceLifetimeDiagnostic;
import java.util.Map;

public final class ResourceLifetimeDiagnosticTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) {
        var cases = Map.ofEntries(
                Map.entry("leak of 'p' [CWE-401] [-Wanalyzer-malloc-leak]", ResourceLifetimeDiagnostic.Kind.LEAK),
                Map.entry("leak of FILE 'f' [CWE-775] [-Wanalyzer-file-leak]", ResourceLifetimeDiagnostic.Kind.LEAK),
                Map.entry("descriptor leak [-Wanalyzer-fd-leak]", ResourceLifetimeDiagnostic.Kind.LEAK),
                Map.entry("double-'free' of 'p' [CWE-415] [-Wanalyzer-double-free]", ResourceLifetimeDiagnostic.Kind.DOUBLE_RELEASE),
                Map.entry("double fclose [-Wanalyzer-double-fclose]", ResourceLifetimeDiagnostic.Kind.DOUBLE_RELEASE),
                Map.entry("double close [-Wanalyzer-fd-double-close]", ResourceLifetimeDiagnostic.Kind.DOUBLE_RELEASE),
                Map.entry("pointer 'p' used after 'free' [-Wuse-after-free]", ResourceLifetimeDiagnostic.Kind.USE_AFTER_RELEASE),
                Map.entry("pointer used after free [-Werror=use-after-free=2]", ResourceLifetimeDiagnostic.Kind.USE_AFTER_RELEASE),
                Map.entry("use after free [-Wanalyzer-use-after-free]", ResourceLifetimeDiagnostic.Kind.USE_AFTER_RELEASE),
                Map.entry("descriptor used after close [-Wanalyzer-fd-use-after-close]", ResourceLifetimeDiagnostic.Kind.USE_AFTER_RELEASE),
                Map.entry("free of non-heap object [-Wanalyzer-free-of-non-heap]", ResourceLifetimeDiagnostic.Kind.INVALID_FREE),
                Map.entry("free of non-heap object [-Wfree-nonheap-object]", ResourceLifetimeDiagnostic.Kind.INVALID_FREE),
                Map.entry("mutex 'm' is not held on every path through here [-Wthread-safety-analysis]", ResourceLifetimeDiagnostic.Kind.LOCK_PAIRING),
                Map.entry("releasing mutex 'm' that was not held [-Wthread-safety-analysis]", ResourceLifetimeDiagnostic.Kind.LOCK_PAIRING),
                Map.entry("acquiring mutex 'm' that is already held [-Wthread-safety-analysis]", ResourceLifetimeDiagnostic.Kind.LOCK_PAIRING),
                Map.entry("mutex 'm' is still held at the end of function [-Werror=thread-safety-analysis]", ResourceLifetimeDiagnostic.Kind.LOCK_PAIRING));
        cases.forEach((message, kind) -> check(ResourceLifetimeDiagnostic.classify(message).orElseThrow() == kind, message));
        for (String message : new String[] {null, "", "memory leak", "[-Wanalyzer-malloc-leak]",
                "leak [-Wanalyzer-malloc-leak] suffix", "warning [-Warray-bounds]",
                "reading variable 'v' requires holding mutex 'm' [-Wthread-safety-analysis]",
                "calling function requires holding mutex [-Wthread-safety-analysis]",
                "possible null dereference [-Wanalyzer-possible-null-dereference]",
                "fake\nwarning [-Wanalyzer-malloc-leak]", "fake\u001b[0m [-Wanalyzer-malloc-leak]",
                " ".repeat(8193) + " [-Wanalyzer-malloc-leak]"}) {
            check(ResourceLifetimeDiagnostic.classify(message).isEmpty(), "unsupported or unrelated diagnostic");
        }
        check(ResourceLifetimeDiagnostic.explanation(ResourceLifetimeDiagnostic.Kind.LEAK).contains("every exit path"), "cleanup guidance");
        check(ResourceLifetimeDiagnostic.explanation(ResourceLifetimeDiagnostic.Kind.LOCK_PAIRING).contains("successful acquisition"), "lock guidance");
        System.out.println("ResourceLifetimeDiagnosticTests PASS: " + checks + " checks");
    }
}
