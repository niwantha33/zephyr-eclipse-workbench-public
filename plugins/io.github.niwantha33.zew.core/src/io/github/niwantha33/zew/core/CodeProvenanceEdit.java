// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

/**
 * Classifies one document change into the provenance edit it records.
 * Pure logic: the recorder works out, from the document, which old lines
 * the change replaced; this class turns that into the origin and the
 * exact line span the model must record.
 *
 * <p>The line count is exact, not guessed: the true change in line count
 * is the newlines the inserted text adds minus the newlines the replaced
 * text removes. A pure insertion of "foo" adds no lines but still touches
 * its line, so it is marked as touched instead of shifting anything.</p>
 *
 * <p>Honest limit: the editor's document events do not say whether text
 * came from the keyboard or the clipboard. A change whose inserted text
 * holds at least two lines of content reads as {@link CodeOrigin#PASTED} —
 * that is how a paste of a block arrives. Anything else reads as
 * {@link CodeOrigin#TYPED}: pressing Enter and a one-line paste are
 * indistinguishable from typing, and are recorded as typed. An AI
 * acceptance is never classified here — the assistant declares it
 * explicitly through
 * {@link CodeProvenance#recordAiAccepted(int, int, String)}, which
 * overrides this classification. Nothing here guesses AI authorship
 * from how the code looks.</p>
 */
public final class CodeProvenanceEdit {
    /**
     * What one change means for the model: the old lines it replaced, how
     * many lines take their place, their origin, and whether the line at
     * the edit point was touched even though no new line was created
     * (a pure insertion or a deletion that leaves a surviving line).
     */
    public record Classified(int firstLine, int lastLine, int newLineCount,
                             CodeOrigin origin, boolean markTouchedLine) {
        public Classified {
            if (firstLine < 1 || newLineCount < 0) {
                throw new IllegalArgumentException(
                        "bad classified edit: " + firstLine + "-" + lastLine
                                + " -> " + newLineCount);
            }
        }
    }

    private CodeProvenanceEdit() {}

    /**
     * Classify a change. {@code firstLine} is the first old line the
     * change touched (1-based); {@code replacedLineCount} is how many old
     * lines the replaced text spanned (0 for a pure insertion);
     * {@code insertedText} and {@code replacedText} are the exact texts.
     */
    public static Classified classify(int firstLine, int replacedLineCount,
                                      String insertedText, String replacedText) {
        if (firstLine < 1 || replacedLineCount < 0) {
            throw new IllegalArgumentException("bad edit position");
        }
        String inserted = insertedText == null ? "" : insertedText;
        String replaced = replacedText == null ? "" : replacedText;
        int delta = newlineCount(inserted) - newlineCount(replaced);
        int newLineCount = Math.max(0, replacedLineCount + delta);
        int lastLine = replacedLineCount == 0 ? firstLine - 1
                : firstLine + replacedLineCount - 1;
        boolean touched = newLineCount == 0 && (!inserted.isEmpty() || !replaced.isEmpty());
        CodeOrigin origin = contentLines(inserted) >= 2 ? CodeOrigin.PASTED : CodeOrigin.TYPED;
        return new Classified(firstLine, lastLine, newLineCount, origin, touched);
    }

    /** Line breaks in a text fragment. */
    public static int newlineCount(String text) {
        if (text == null) return 0;
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') count++;
        }
        return count;
    }

    /** Non-empty lines in a text fragment (a line with only spaces does not count). */
    public static int contentLines(String text) {
        if (text == null || text.isEmpty()) return 0;
        int count = 0;
        for (String line : text.split("\n", -1)) {
            if (!line.trim().isEmpty()) count++;
        }
        return count;
    }
}
