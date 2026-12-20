// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Write-time provenance for one file: which lines were typed, pasted, or
 * accepted from AI, and which have no record. Pure logic — no disk, no
 * editor, no network — so the model is testable on its own and the editor
 * only feeds it edit events.
 *
 * <p>Ranges are 1-based inclusive line numbers. Lines with no recorded
 * range are {@link CodeOrigin#UNKNOWN}. Adjacent ranges with the same
 * origin and source are merged, so the map stays small.</p>
 *
 * <p>An edit replaces the old lines {@code [firstLine, lastLine]} with
 * {@code newLineCount} new lines. Ranges after the edit shift with the
 * lines; ranges overlapping the edit are clipped to the surviving parts;
 * the new lines take the edit's origin. A hand edit therefore reclassifies
 * exactly the lines it touched to {@link CodeOrigin#TYPED}, and an
 * AI-accepted range keeps its label until a hand edit touches it.</p>
 */
public final class CodeProvenance {
    /** Cap on recorded ranges per file; past it, new edits stop being recorded. */
    public static final int MAX_RANGES_PER_FILE = 500;

    /** One recorded range: lines [firstLine, lastLine] share an origin. */
    public record Range(int firstLine, int lastLine, CodeOrigin origin, String source) {
        public Range {
            Objects.requireNonNull(origin);
            if (firstLine < 1 || lastLine < firstLine) {
                throw new IllegalArgumentException(
                        "range must be 1-based and non-empty: " + firstLine + "-" + lastLine);
            }
            source = source == null ? "" : source;
        }

        /** True when this range covers the line. */
        public boolean covers(int line) {
            return line >= firstLine && line <= lastLine;
        }
    }

    private final List<Range> ranges = new ArrayList<>();

    /** An empty provenance: every line is UNKNOWN. */
    public static CodeProvenance empty() {
        return new CodeProvenance();
    }

    /** Recorded ranges, in line order, never overlapping. */
    public List<Range> ranges() {
        return List.copyOf(ranges);
    }

    public boolean isEmpty() {
        return ranges.isEmpty();
    }

    /** The origin of one line; UNKNOWN when no range covers it. */
    public CodeOrigin originAt(int line) {
        if (line < 1) return CodeOrigin.UNKNOWN;
        for (Range range : ranges) {
            if (range.covers(line)) return range.origin();
            if (range.firstLine() > line) break;
        }
        return CodeOrigin.UNKNOWN;
    }

    /** The source recorded for an AI-accepted line (e.g. the assistant's name), or "". */
    public String sourceAt(int line) {
        if (line < 1) return "";
        for (Range range : ranges) {
            if (range.covers(line)) return range.source();
            if (range.firstLine() > line) break;
        }
        return "";
    }

    /** True when any line in the range is AI-accepted. */
    public boolean hasAiAccepted(int firstLine, int lastLine) {
        for (Range range : ranges) {
            if (range.lastLine() < firstLine) continue;
            if (range.firstLine() > lastLine) break;
            if (range.origin() == CodeOrigin.AI_ACCEPTED) return true;
        }
        return false;
    }

    /**
     * Apply a document edit. {@code firstLine} to {@code lastLine} are the
     * old lines being replaced (an empty range, {@code lastLine < firstLine},
     * means a pure insertion at {@code firstLine}); {@code newLineCount} is
     * how many lines replace them. The new lines take {@code origin}.
     * Out-of-range inputs are ignored, never thrown.
     */
    public void applyEdit(int firstLine, int lastLine, int newLineCount,
                          CodeOrigin origin, String source) {
        if (origin == null || firstLine < 1 || newLineCount < 0) return;
        // Normalize any empty interval before computing its length.
        lastLine = Math.max(lastLine, firstLine - 1);
        if (newLineCount > 0 && (long) firstLine + newLineCount - 1 > Integer.MAX_VALUE) return;
        int replaced = lastLine - firstLine + 1;
        int delta = newLineCount - replaced;
        var kept = new ArrayList<Range>();
        for (Range range : ranges) {
            // Validate shifted survivors before changing the recorded ranges.
            if (range.lastLine() > lastLine && (long) range.lastLine() + delta > Integer.MAX_VALUE) return;
            if (range.lastLine() < firstLine) {
                kept.add(range);
            } else if (range.firstLine() > lastLine) {
                kept.add(new Range(range.firstLine() + delta, range.lastLine() + delta,
                        range.origin(), range.source()));
            } else {
                // Overlapping range: keep the surviving head and tail.
                if (range.firstLine() < firstLine) {
                    kept.add(new Range(range.firstLine(), firstLine - 1,
                            range.origin(), range.source()));
                }
                long tailFirst = (long) lastLine + 1 + delta;
                long tailLast = (long) range.lastLine() + delta;
                if (tailFirst <= tailLast) {
                    kept.add(new Range((int) tailFirst, (int) tailLast, range.origin(), range.source()));
                }
            }
        }
        ranges.clear();
        ranges.addAll(kept);
        if (newLineCount > 0) {
            addRange(new Range(firstLine, (int) ((long) firstLine + newLineCount - 1), origin,
                    origin == CodeOrigin.AI_ACCEPTED ? cleanSource(source) : ""));
        }
        mergeAdjacent();
        // Splitting a previously recorded range can itself exceed the cap.
        // Omitted ranges remain UNKNOWN, never assigned a fabricated origin.
        if (ranges.size() > MAX_RANGES_PER_FILE) {
            ranges.subList(MAX_RANGES_PER_FILE, ranges.size()).clear();
        }
    }

    /** Mark lines as accepted from AI. The source names the assistant, e.g. "chatgpt". */
    public void recordAiAccepted(int firstLine, int lastLine, String source) {
        if (firstLine < 1 || lastLine < firstLine) return;
        applyEdit(firstLine, lastLine, lastLine - firstLine + 1,
                CodeOrigin.AI_ACCEPTED, source);
    }

    /** Mark lines as typed by hand. */
    public void recordTyped(int firstLine, int lastLine) {
        if (firstLine < 1 || lastLine < firstLine) return;
        applyEdit(firstLine, lastLine, lastLine - firstLine + 1, CodeOrigin.TYPED, "");
    }

    /** Mark lines as pasted in (as opposed to typed by hand). */
    public void recordPasted(int firstLine, int lastLine) {
        if (firstLine < 1 || lastLine < firstLine) return;
        applyEdit(firstLine, lastLine, lastLine - firstLine + 1, CodeOrigin.PASTED, "");
    }

    /** Rebuild from stored ranges (the sidecar loader's output). Bad ranges are skipped. */
    public static CodeProvenance fromRanges(List<Range> stored) {
        var provenance = new CodeProvenance();
        if (stored == null) return provenance;
        for (Range range : stored) {
            if (range == null) continue;
            provenance.addRange(range);
        }
        provenance.mergeAdjacent();
        return provenance;
    }

    private void addRange(Range range) {
        if (ranges.size() >= MAX_RANGES_PER_FILE) return;
        // Keep the list ordered and non-overlapping: the caller (applyEdit)
        // already removed overlaps; fromRanges may hand us overlapping
        // ranges, so drop any that overlap what is already stored.
        for (Range existing : ranges) {
            if (range.firstLine() <= existing.lastLine()
                    && range.lastLine() >= existing.firstLine()) return;
        }
        int at = 0;
        while (at < ranges.size() && ranges.get(at).firstLine() < range.firstLine()) at++;
        ranges.add(at, range);
    }

    private void mergeAdjacent() {
        if (ranges.size() < 2) return;
        var merged = new ArrayList<Range>();
        Range current = ranges.get(0);
        for (int i = 1; i < ranges.size(); i++) {
            Range next = ranges.get(i);
            if (next.firstLine() == current.lastLine() + 1
                    && next.origin() == current.origin()
                    && next.source().equals(current.source())) {
                current = new Range(current.firstLine(), next.lastLine(),
                        current.origin(), current.source());
            } else {
                merged.add(current);
                current = next;
            }
        }
        merged.add(current);
        ranges.clear();
        ranges.addAll(merged);
    }

    /** A source name is free text from a caller: keep it short and one line. */
    static String cleanSource(String source) {
        if (source == null) return "";
        String cleaned = source.replaceAll("[\\r\\n\\t]", " ").trim();
        return cleaned.length() > 64 ? cleaned.substring(0, 64).trim() : cleaned;
    }
}
