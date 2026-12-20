// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Advisory sign-off summary for flash time: plain counts over the
 * sign-off gate verdicts of a project's files, so the human sees
 * before flashing whether AI-written code is still unreviewed.
 *
 * <p>Advisory only, by design. The sign-off sidecar is a local review
 * record, not authenticated approval (see RAC-15: editable local
 * records must not be accepted as authorization), so this summary
 * never blocks a flash and never claims approval. Unsigned means
 * "not yet reviewed here", not "bad code"; unproven means signed but
 * a required check is open again. The human decides.</p>
 *
 * <p>Pure logic over verdicts the caller already computed — it runs
 * no scan of its own. Bounded: at most {@link #MAX_FILES} verdicts
 * are counted and at most {@link #MAX_LISTED_FILES} files are named
 * in the message, so a huge or hostile store cannot flood the
 * dialog. Null verdicts are skipped; a null list reads as nothing
 * to report, matching the gate's fail-closed-but-quiet behaviour
 * for missing data.</p>
 */
public final class CodeSignoffAdvisory {
    /** Most file verdicts counted; the provenance store caps at the same bound. */
    public static final int MAX_FILES = 100;
    /** Most files named in the message before "and N more". */
    public static final int MAX_LISTED_FILES = 10;

    /**
     * Counts over the counted verdicts. {@code uncheckedFiles} are
     * files with AI-written ranges whose verdict could not be
     * computed (unreadable, oversized); they are reported, never
     * silently treated as signed.
     */
    public record Advisory(int filesChecked, int uncheckedFiles, int aiRanges,
                           int unsigned, int unproven, int signed,
                           List<String> attentionFiles, int attentionFileTotal) {
        public Advisory {
            attentionFiles = attentionFiles == null ? List.of() : List.copyOf(attentionFiles);
        }

        /** True when the human should see the advisory before flashing. */
        public boolean needsAttention() {
            return unsigned > 0 || unproven > 0 || uncheckedFiles > 0;
        }

        /**
         * Plain-language advisory for the flash dialog, or empty
         * when there is nothing to surface. The wording stays
         * honest: a local record, not authenticated approval, and
         * the flash stays the human's choice.
         */
        public String message() {
            if (!needsAttention()) return "";
            var out = new StringBuilder("Before you flash:\n");
            if (unsigned > 0) {
                out.append("• ").append(unsigned)
                        .append(unsigned == 1 ? " AI-written range has" : " AI-written ranges have")
                        .append(" no sign-off yet.\n");
            }
            if (unproven > 0) {
                out.append("• ").append(unproven)
                        .append(unproven == 1 ? " signed AI-written range has" : " signed AI-written ranges have")
                        .append(" a required check open again.\n");
            }
            if (uncheckedFiles > 0) {
                out.append("• ").append(uncheckedFiles)
                        .append(uncheckedFiles == 1 ? " file with AI-written code could" : " files with AI-written code could")
                        .append(" not be checked.\n");
            }
            if (!attentionFiles.isEmpty()) {
                out.append("In: ").append(String.join(", ", attentionFiles));
                int more = attentionFileTotal - attentionFiles.size();
                if (more > 0) out.append(", and ").append(more).append(" more");
                out.append(".\n");
            }
            out.append("Unsigned means not yet reviewed here, not bad code. "
                    + "Sign-off is a local record only, not authenticated approval.\n"
                    + "Flash anyway?");
            return out.toString();
        }
    }

    private CodeSignoffAdvisory() {}

    /**
     * Summarize gate verdicts into flash-time counts.
     * {@code uncheckedFiles} is the caller's count of files with
     * AI-written ranges it could not judge; negative reads as zero.
     */
    public static Advisory summarize(List<CodeSignoffGate.Verdict> verdicts, int uncheckedFiles) {
        int files = 0, ranges = 0, unsigned = 0, unproven = 0, signed = 0;
        var attention = new ArrayList<String>();
        int attentionTotal = 0;
        if (verdicts != null) {
            for (CodeSignoffGate.Verdict verdict : verdicts) {
                if (verdict == null) continue;
                if (files >= MAX_FILES) break;
                files++;
                boolean fileNeedsAttention = false;
                for (CodeSignoffGate.RangeVerdict range : verdict.ranges()) {
                    ranges++;
                    switch (range.status()) {
                        case UNSIGNED -> { unsigned++; fileNeedsAttention = true; }
                        case UNPROVEN -> { unproven++; fileNeedsAttention = true; }
                        case SIGNED -> signed++;
                    }
                }
                if (fileNeedsAttention) {
                    attentionTotal++;
                    if (attention.size() < MAX_LISTED_FILES) attention.add(verdict.file());
                }
            }
        }
        return new Advisory(files, Math.max(0, uncheckedFiles), ranges,
                unsigned, unproven, signed, attention, attentionTotal);
    }
}
