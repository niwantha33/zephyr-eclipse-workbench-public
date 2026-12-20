// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;

public final class ProvenanceBoundaryTests {
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static void check(boolean value, String label) {
        checks++;
        if (!value) failures.add(label);
    }
    private static void unchanged(CodeProvenance p, Runnable edit, String label) {
        var before = p.ranges();
        boolean threw = false;
        try { edit.run(); } catch (RuntimeException error) { threw = true; }
        check(!threw && before.equals(p.ranges()), label);
    }
    public static void main(String[] args) {
        int max = Integer.MAX_VALUE;
        var p = CodeProvenance.empty();
        p.recordAiAccepted(max - 1, max, "fixture");
        unchanged(p, () -> p.applyEdit(1, 0, 1, CodeOrigin.TYPED, ""), "shift overflow ignored");
        unchanged(p, () -> p.applyEdit(max, max, 2, CodeOrigin.TYPED, ""), "new range overflow ignored");
        unchanged(p, () -> p.applyEdit(1, Integer.MIN_VALUE, 0, CodeOrigin.TYPED, ""), "empty insertion normalized");
        var q = CodeProvenance.empty();
        q.recordTyped(1, 1);
        unchanged(q, () -> q.applyEdit(max, max - 1, 2, CodeOrigin.TYPED, ""), "invalid edit preserves earlier state");
        q.recordAiAccepted(max, max, "fixture");
        q.applyEdit(max, max, 0, CodeOrigin.TYPED, "");
        check(q.ranges().size() == 1 && q.originAt(max) == CodeOrigin.UNKNOWN, "maximum line deletion");
        q.recordAiAccepted(max - 1, max, "fixture");
        q.applyEdit(max, max, 1, CodeOrigin.PASTED, "");
        check(q.originAt(max - 1) == CodeOrigin.AI_ACCEPTED && q.originAt(max) == CodeOrigin.PASTED,
                "maximum line replacement");
        var capped = CodeProvenance.empty();
        capped.recordAiAccepted(1, 3, "fixture");
        for (int i = 0; i < CodeProvenance.MAX_RANGES_PER_FILE - 1; i++) capped.recordTyped(5 + i * 2, 5 + i * 2);
        check(capped.ranges().size() == CodeProvenance.MAX_RANGES_PER_FILE, "initial cap");
        capped.applyEdit(2, 2, 1, CodeOrigin.TYPED, "");
        check(capped.ranges().size() <= CodeProvenance.MAX_RANGES_PER_FILE, "split respects cap");
        check(capped.originAt(1) == CodeOrigin.AI_ACCEPTED && capped.originAt(3) == CodeOrigin.AI_ACCEPTED,
                "surviving AI ranges retained");
        check(capped.originAt(2) != CodeOrigin.AI_ACCEPTED, "edited line never falsely retains old AI origin");
        check(capped.originAt(1001) == CodeOrigin.UNKNOWN, "discarded range is unknown");
        int previous = 0;
        boolean ordered = true;
        for (var range : capped.ranges()) {
            ordered &= range.firstLine() > previous && range.lastLine() >= range.firstLine();
            previous = range.lastLine();
        }
        check(ordered, "ordered nonoverlapping ranges");
        var insert = CodeProvenance.empty();
        insert.recordAiAccepted(2, 5, "fixture");
        insert.applyEdit(4, -10, 2, CodeOrigin.TYPED, "");
        check(insert.originAt(2) == CodeOrigin.AI_ACCEPTED && insert.originAt(3) == CodeOrigin.AI_ACCEPTED
                && insert.originAt(4) == CodeOrigin.TYPED && insert.originAt(5) == CodeOrigin.TYPED
                && insert.originAt(6) == CodeOrigin.AI_ACCEPTED && insert.originAt(7) == CodeOrigin.AI_ACCEPTED,
                "noncanonical empty interval treated as insertion");
        var rule = new R04DeclaredAiRule();
        var findings = rule.check("app.c", List.of("int a;", "int b;", "int c;"), capped);
        check(findings.size() == 1 && findings.get(0).line() == 2 && findings.get(0).severity() == CodeSeverity.ADVISORY,
                "unknown range remains explicit R-04 evidence");
        if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
        System.out.println("ProvenanceBoundaryTests PASS: " + checks + " checks");
    }
}
