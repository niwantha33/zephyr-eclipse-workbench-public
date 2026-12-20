// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.ui.CodeAssuranceReviewModel;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Cross-language evidence contract; consumes real CLI output, not a JSON mock. */
public final class CodeAssuranceReportRoundTrip {
    public static void main(String[] args) throws Exception {
        byte[] bytes;
        try (InputStream input = Files.newInputStream(Path.of(args[0]))) {
            bytes = input.readNBytes(CodeAssuranceReviewModel.MAX_BYTES + 1);
        }
        var report = CodeAssuranceReviewModel.parseReport(bytes);
        if (!report.verdict().equals("BLOCKED") || !report.profile().equals("strict")
                || !report.commit().equals(args[1]) || report.coverage().size() != 17
                || report.sources().stream().noneMatch(s -> s.state().equals("partial-observation"))
                || report.findings().stream().noneMatch(f -> f.rule().equals("R-03")
                        && f.path().equals("src/unsafe.cpp") && f.severity().equals("REQUIRED"))
                || report.origins().stream().noneMatch(c -> c.state().equals("missing-declaration"))) {
            throw new AssertionError("Inconsistent real CLI-to-Studio report");
        }
        System.out.println("CodeAssuranceReportRoundTrip PASS");
    }
}
