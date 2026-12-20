// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The sign-off gate (R-05 in the rules document): the pre-merge /
 * pre-flash verdict for a file's AI-written code. Pure logic — it reads
 * a rule-engine report, write-time provenance and sign-off records, and
 * says in plain language whether the file may go forward.
 *
 * <p>How a range is judged. Only lines the IDE saw accepted from AI are
 * gated; typed, pasted and unknown lines are not — unknown origin is
 * R-04's job, not the gate's. Each AI-written range is one of:</p>
 * <ul>
 *   <li>{@link RangeStatus#UNSIGNED} — no valid sign-off. A blocker.</li>
 *   <li>{@link RangeStatus#UNPROVEN} — signed, but a REQUIRED rule
 *   finding is still open inside the range, so the code the human
 *   signed is not the code that passes the checks. Trust is earned by
 *   passing the checks; a signed range that later fails one returns
 *   here. A blocker.</li>
 *   <li>{@link RangeStatus#SIGNED} — signed, and no REQUIRED finding
 *   is open in the range. Passes. Advisory findings do not block: the
 *   human saw them when they signed.</li>
 * </ul>
 * <p>A sign-off is valid only for the exact range it was made on and
 * only while the content hash still matches (see
 * {@link CodeSignoff#isSigned}). The gate reuses the engine's scan —
 * it never re-implements a rule check — so a finding's severity is
 * whatever the project's config says it is: a team that lowers a rule
 * to Advisory un-blocks it, exactly as the scan does.</p>
 *
 * <p>R-05 is enforced here, not as an engine rule: the engine has no
 * access to the sign-off store, and a rule that ran inside the engine
 * would need it. The catalogue keeps R-05 as not-yet-implemented by the
 * engine, and this gate is where the sign-off is actually checked. The
 * scan command shows this verdict with its summary, so the gate is
 * visible everywhere the scan is.</p>
 */
public final class CodeSignoffGate {
    /** The state of one AI-written range at gate time. */
    public enum RangeStatus {
        /** No valid sign-off for this range. */
        UNSIGNED,
        /** Signed off, and no REQUIRED finding is open in the range. */
        SIGNED,
        /** Signed off, but a REQUIRED finding is still open in the range. */
        UNPROVEN
    }

    /** One AI-written range and its state. */
    public record RangeVerdict(int firstLine, int lastLine, String source,
                               RangeStatus status, String signer, int openRequiredFindings) {
        public RangeVerdict {
            if (firstLine < 1 || lastLine < firstLine) {
                throw new IllegalArgumentException(
                        "gate range must be 1-based and non-empty: " + firstLine + "-" + lastLine);
            }
            source = source == null ? "" : source;
            signer = signer == null ? "" : signer;
            if (openRequiredFindings < 0) {
                throw new IllegalArgumentException("open required findings must not be negative");
            }
        }
    }

    /** The gate's verdict for one file. */
    public record Verdict(String file, boolean blocked, List<RangeVerdict> ranges, String note) {
        public Verdict {
            Objects.requireNonNull(file);
            ranges = List.copyOf(ranges);
            note = note == null ? "" : note;
        }

        /** Unsigned ranges: AI-written code nobody has reviewed yet. */
        public long unsignedCount() {
            return ranges.stream().filter(r -> r.status() == RangeStatus.UNSIGNED).count();
        }

        /** Signed ranges that have since failed a required check. */
        public long unprovenCount() {
            return ranges.stream().filter(r -> r.status() == RangeStatus.UNPROVEN).count();
        }

        /** Plain-language verdict, one line per AI-written range. */
        public String summary() {
            var out = new StringBuilder();
            if (ranges.isEmpty()) {
                out.append("Sign-off gate: PASS — no AI-written code in ").append(file)
                        .append(", nothing to sign off.");
            } else if (blocked) {
                long unsigned = unsignedCount();
                long unproven = unprovenCount();
                out.append("Sign-off gate: BLOCKED — ").append(unsigned + unproven)
                        .append(" of ").append(ranges.size())
                        .append(ranges.size() == 1 ? " AI-written range needs review in "
                                : " AI-written ranges need review in ")
                        .append(file).append(" (");
                var parts = new ArrayList<String>();
                if (unsigned > 0) parts.add(unsigned + " unsigned");
                if (unproven > 0) parts.add(unproven + " unproven");
                out.append(String.join(", ", parts)).append(").");
            } else if (ranges.size() == 1) {
                out.append("Sign-off gate: PASS — the AI-written range in ")
                        .append(file).append(" is signed off.");
            } else {
                out.append("Sign-off gate: PASS — all ").append(ranges.size())
                        .append(" AI-written ranges in ")
                        .append(file).append(" are signed off.");
            }
            for (RangeVerdict range : ranges) {
                out.append("\n  lines ").append(range.firstLine());
                if (range.lastLine() != range.firstLine()) out.append("-").append(range.lastLine());
                out.append(" AI-written");
                if (!range.source().isEmpty()) out.append(" (").append(range.source()).append(")");
                switch (range.status()) {
                    case UNSIGNED -> out.append(" — UNSIGNED: no sign-off yet.");
                    case SIGNED -> out.append(" — SIGNED by ").append(range.signer()).append(".");
                    case UNPROVEN -> out.append(" — UNPROVEN: signed by ").append(range.signer())
                            .append(", but ").append(range.openRequiredFindings())
                            .append(range.openRequiredFindings() == 1
                                    ? " required finding is still open."
                                    : " required findings are still open.");
                }
            }
            if (!note.isEmpty()) out.append("\n").append(note);
            return out.toString();
        }
    }

    private CodeSignoffGate() {}

    /**
     * Judge a file. {@code lines} is the file split into lines, in
     * order; {@code report} is the engine's scan of the same content
     * (never null — the gate reuses the scan, it does not run one). A
     * null provenance means no provenance was supplied: the gate cannot
     * see AI-written code, so it passes with a note, exactly as R-04
     * reports nothing without data. A null sign-off store reads as
     * "nothing signed". A null or short line list clips ranges to what
     * exists; a range past the end of the content is skipped.
     */
    public static Verdict check(String file, List<String> lines, CodeProvenance provenance,
                                CodeSignoff signoff, CodeRuleEngine.Report report) {
        Objects.requireNonNull(file);
        Objects.requireNonNull(report);
        List<String> safeLines = lines == null ? List.of() : lines;
        if (provenance == null) {
            return new Verdict(file, false, List.of(),
                    "No provenance was supplied, so the gate cannot see AI-written code.");
        }
        CodeSignoff safeSignoff = signoff == null ? CodeSignoff.empty() : signoff;
        var verdicts = new ArrayList<RangeVerdict>();
        for (CodeProvenance.Range range : provenance.ranges()) {
            if (range.origin() != CodeOrigin.AI_ACCEPTED) continue;
            int first = Math.max(1, range.firstLine());
            int last = Math.min(safeLines.size(), range.lastLine());
            if (first > last) continue;
            int required = 0;
            for (CodeFinding finding : report.findings()) {
                if (finding.severity() == CodeSeverity.REQUIRED
                        && finding.line() >= first && finding.line() <= last) required++;
            }
            boolean signed = safeSignoff.isSigned(first, last, safeLines);
            RangeStatus status = !signed ? RangeStatus.UNSIGNED
                    : required > 0 ? RangeStatus.UNPROVEN : RangeStatus.SIGNED;
            String signer = "";
            if (signed) {
                CodeSignoff.Record record = safeSignoff.recordFor(first, last);
                if (record != null) signer = record.signer();
            }
            verdicts.add(new RangeVerdict(first, last, range.source(), status, signer, required));
        }
        boolean blocked = verdicts.stream().anyMatch(v -> v.status() != RangeStatus.SIGNED);
        return new Verdict(file, blocked, verdicts, "");
    }
}
