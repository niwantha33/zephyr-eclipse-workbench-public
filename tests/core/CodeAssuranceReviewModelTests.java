// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.ui.CodeAssuranceReviewModel;
import io.github.niwantha33.zew.ui.MemoryProfilerJson;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

public final class CodeAssuranceReviewModelTests {
    private static final String COMMIT = "a".repeat(40);
    private static final String BASE = "b".repeat(40);
    private static final String POLICY = "c".repeat(64);
    private static final String SOURCE = "d".repeat(64);
    private static int checks;
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static void rejects(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Invalid input accepted");
        } catch (IllegalArgumentException expected) { checks++; }
    }
    private static String report() {
        var rules = new ArrayList<String>();
        var coverage = new ArrayList<String>();
        for (String prefix : new String[] {"REL-", "HP-", "R-"}) {
            for (int i = 1; i <= (prefix.equals("R-") ? 5 : 6); i++) {
                String rule = prefix + "0" + i;
                rules.add("\"" + rule + "\":{\"severity\":\"REQUIRED\",\"enabled\":true}");
                coverage.add("\"" + rule + "\":\"unassessed\"");
            }
        }
        return """
                {"schema":1,"profile":"strict","verdict":"BLOCKED","merge_authorized":false,
                 "flash_authorized":false,"commit":"%s","base_commit":"%s","policy_sha256":"%s",
                 "policy":{"profile":"strict","rules":{%s}},"coverage":{%s},
                 "sources":[{"path":"src/app.c","sha256":"%s","state":"lexical-observation"}],
                 "findings":[{"rule":"R-03","severity":"REQUIRED","path":"src/app.c","line":2,"source_sha256":"%s"}],
                 "removed_paths":[],"blockers":["trusted-build-evidence-missing"],"deviations":[],
                 "provenance":{"rights_counts":{"missing-record":1},"rights_review_authenticated":false,
                  "authorship_verified":false,"origin_state":"comparison-recorded",
                  "origin_changes":[{"path":"src/app.c","change":"modified","state":"missing-declaration",
                  "declared_origin":"unknown","authorship_verified":false}],
                  "rights_changes":[{"path":"src/app.c","change":"modified","rights_evidence":"missing-record",
                  "review_authenticated":false}]}}
                """.formatted(COMMIT, BASE, POLICY, String.join(",", rules), String.join(",", coverage), SOURCE, SOURCE);
    }
    private static String review(String evidence) {
        return """
                {"schema":1,"rule":"R-05","signature_verified":true,"merge_authorized":false,
                 "flash_authorized":false,"verdict":"BLOCKED","review_state":"signed-approval",
                 "purpose":"merge-review","reviewer":"fixture-reviewer","evidence_sha256":"%s",
                 "commit":"%s","base_commit":"%s","policy_sha256":"%s","statement_sha256":"%s",
                 "context_sha256":"%s","trust_sha256":"%s","expires_at":2000000000}
                """.formatted(evidence, COMMIT, BASE, POLICY, SOURCE, SOURCE, SOURCE);
    }
    public static void main(String[] args) {
        String json = report();
        var parsed = CodeAssuranceReviewModel.parseReport(bytes(json));
        check(parsed.findings().size() == 1 && parsed.findings().get(0).line() == 2, "finding");
        check(parsed.coverage().size() == 17, "all rule coverage");
        var partial = CodeAssuranceReviewModel.parseReport(bytes(json.replace(
                "\"state\":\"lexical-observation\"", "\"state\":\"partial-observation\"")));
        check(partial.sources().get(0).state().equals("partial-observation")
                && partial.findings().size() == 1, "partial coverage retains findings");
        check(parsed.origins().get(0).origin().equals("unknown"), "unknown origin");
        check(parsed.rightsDetailsAvailable() && parsed.rights().size() == 1, "per-path rights evidence");
        check(parsed.rightsCounts().get("missing-record") == 1, "rights counts");
        check(parsed.sha256().equals(CodeAssuranceReviewModel.sha256(bytes(json))), "exact report identity");
        var signed = CodeAssuranceReviewModel.parseReview(bytes(review(parsed.sha256())), parsed);
        check(signed.matchesReport() && signed.state().equals("signed-approval"), "matching imported claim");
        check(!CodeAssuranceReviewModel.parseReview(bytes(review(SOURCE)), parsed).matchesReport(), "stale report identity");
        check(!CodeAssuranceReviewModel.parseReview(bytes(review(parsed.sha256()).replace(COMMIT, BASE)), parsed)
                .matchesReport(), "stale commit");
        rejects(() -> CodeAssuranceReviewModel.parseReview(bytes(review(parsed.sha256()).replace("\"signature_verified\":true",
                "\"signature_verified\":false")), parsed));
        for (String bad : new String[] {
                json.replace("\"merge_authorized\":false", "\"merge_authorized\":true"),
                json.replace("\"schema\":1", "\"schema\":1,\"schema\":1"),
                json.replace("\"schema\":1", "\"schema\":1,\"policy.profile\":\"strict\""),
                json.replace("\"verdict\":\"BLOCKED\"", "\"verdict\":\"PASS\""),
                json.replace("\"line\":2", "\"line\":0"),
                json.replace("\"source_sha256\":\"" + SOURCE, "\"source_sha256\":\"" + POLICY),
                json.replace("\"state\":\"lexical-observation\"", "\"state\":\"unassessed\""),
                json.replace("\"rule\":\"R-03\"", "\"rule\":\"R-99\""),
                json.replace("\"R-05\":\"unassessed\"", "\"bad\":\"unassessed\""),
                json.replace("\"schema\":1", "\"schema\":1,\"extra\":{},\"extra\":{}"),
                json + "{}", "{}", " ".repeat(CodeAssuranceReviewModel.MAX_BYTES + 1)}) {
            rejects(() -> CodeAssuranceReviewModel.parseReport(bytes(bad)));
        }
        check(CodeAssuranceReviewModel.safeSourcePath("src/app.c"), "normal source");
        check(CodeAssuranceReviewModel.safeSourcePath("include/board.hpp"), "normal header");
        for (String path : new String[] {"../app.c", "/tmp/app.c", "src/../app.c", "C:\\app.c",
                "src\\app.c", "src//app.c", "src/app.txt", "src/a\n.c", "src/\u202eapp.c"}) {
            check(!CodeAssuranceReviewModel.safeSourcePath(path), "unsafe path refused");
        }
        check(CodeAssuranceReviewModel.display("a\nb\u202e").equals("a?b?"), "display control escaping");
        check(MemoryProfilerJson.parseFields("{\"a.b\":1}").size() == 1, "legacy adapter unchanged");
        rejects(() -> MemoryProfilerJson.parseStrictFields("{\"a.b\":1}"));
        rejects(() -> MemoryProfilerJson.parseStrictFields("{\"x\":{},\"x\":{}}"));
        System.out.println("CodeAssuranceReviewModelTests PASS: " + checks + " checks");
    }
}
