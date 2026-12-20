// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Display text for provenance: what a line is, and what a file is made
 * of. Pure logic — the editor only shows what this class writes.
 *
 * <p>Labels are plain words, never accusations. A line with no record is
 * "unknown origin", not "AI-written". Only lines the IDE actually saw
 * accepted from AI are called "AI-written".</p>
 */
public final class CodeProvenanceLabels {
    private CodeProvenanceLabels() {}

    /** Label for one line, e.g. "AI-written (chatgpt)" or "unknown origin". */
    public static String labelFor(CodeProvenance provenance, int line) {
        if (provenance == null) return CodeOrigin.UNKNOWN.label();
        CodeOrigin origin = provenance.originAt(line);
        if (origin == CodeOrigin.AI_ACCEPTED) {
            String source = provenance.sourceAt(line);
            return source.isEmpty() ? origin.label() : origin.label() + " (" + source + ")";
        }
        return origin.label();
    }

    /**
     * One-line summary of a file's origins over its lines, e.g.
     * "3 lines AI-written, 12 typed, 1 pasted, 40 unknown origin".
     * Only origins that occur are listed, in a fixed order.
     */
    public static String summaryFor(CodeProvenance provenance, int totalLines) {
        if (provenance == null) {
            return totalLines == 1 ? "1 line, unknown origin."
                    : totalLines + " lines, unknown origin.";
        }
        var counts = new EnumMap<CodeOrigin, Integer>(CodeOrigin.class);
        for (int line = 1; line <= totalLines; line++) {
            counts.merge(provenance.originAt(line), 1, Integer::sum);
        }
        var parts = new java.util.ArrayList<String>();
        for (CodeOrigin origin : List.of(CodeOrigin.AI_ACCEPTED, CodeOrigin.TYPED,
                CodeOrigin.PASTED, CodeOrigin.UNKNOWN)) {
            int count = counts.getOrDefault(origin, 0);
            if (count > 0) {
                parts.add(count + (count == 1 ? " line " : " lines ") + origin.label());
            }
        }
        if (parts.isEmpty()) return "No lines recorded.";
        return String.join(", ", parts) + ".";
    }

    /** Counts per origin over a file's lines, for summaries and tests. */
    public static Map<CodeOrigin, Integer> countsFor(CodeProvenance provenance, int totalLines) {
        var counts = new EnumMap<CodeOrigin, Integer>(CodeOrigin.class);
        if (provenance == null || totalLines < 1) return counts;
        for (int line = 1; line <= totalLines; line++) {
            counts.merge(provenance.originAt(line), 1, Integer::sum);
        }
        return Map.copyOf(counts);
    }
}
