// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Human sign-off records for one file: which AI-written ranges a named
 * human reviewed, explained and took responsibility for. Pure logic — no
 * disk, no editor, no network — so the model is testable on its own.
 *
 * <p>A record is bound to the exact lines it covers AND to a short hash
 * of those lines' content. If the code is edited, moved or rewritten,
 * the hash no longer matches and the sign-off is stale: the range reads
 * as unsigned again and must be re-signed. A sign-off never silently
 * applies to different code. A hand edit also reclassifies the touched
 * lines to TYPED in the provenance record (see {@link CodeProvenance}),
 * so an edited AI range stops being AI-written at all.</p>
 *
 * <p>The record also keeps the explain-back question the human was
 * asked and the answer they gave. The question proves the human looked
 * and thought; the answer is never graded — any non-empty answer
 * counts. What matters is that a named human read the code and owned
 * it, not that they passed a quiz.</p>
 */
public final class CodeSignoff {
    /** A file stops taking new sign-off records past this many. */
    public static final int MAX_RECORDS_PER_FILE = 100;
    /** A signer name is free text from the machine: keep it short and one line. */
    public static final int MAX_SIGNER_CHARS = 64;
    /** The explain-back question and answer are bounded like everything else. */
    public static final int MAX_QUESTION_CHARS = 500;
    public static final int MAX_ANSWER_CHARS = 500;
    /** Characters kept of the SHA-256 content hash: short, still unambiguous here. */
    public static final int HASH_CHARS = 16;

    /** One signed range: lines [firstLine, lastLine] as they were when signed. */
    public record Record(int firstLine, int lastLine, String contentHash, String signer,
                         long signedAtMillis, String question, String answer) {
        public Record {
            if (firstLine < 1 || lastLine < firstLine) {
                throw new IllegalArgumentException(
                        "sign-off range must be 1-based and non-empty: " + firstLine + "-" + lastLine);
            }
            Objects.requireNonNull(contentHash);
            Objects.requireNonNull(signer);
            Objects.requireNonNull(question);
            Objects.requireNonNull(answer);
            if (!contentHash.matches("[0-9a-f]{" + HASH_CHARS + "}")) {
                throw new IllegalArgumentException("content hash must be " + HASH_CHARS
                        + " lower-case hex characters: " + contentHash);
            }
            if (signedAtMillis < 0) {
                throw new IllegalArgumentException("signed-at must not be negative");
            }
        }
    }

    private final List<Record> records = new ArrayList<>();

    /** No sign-offs recorded. */
    public static CodeSignoff empty() {
        return new CodeSignoff();
    }

    /** Recorded sign-offs, in line order. */
    public List<Record> records() {
        return List.copyOf(records);
    }

    public boolean isEmpty() {
        return records.isEmpty();
    }

    /** The record for an exact range, or null when the range was never signed. */
    public Record recordFor(int firstLine, int lastLine) {
        for (Record record : records) {
            if (record.firstLine() == firstLine && record.lastLine() == lastLine) return record;
            if (record.firstLine() > firstLine) break;
        }
        return null;
    }

    /**
     * Is this range signed off against the lines as they are now? The
     * record must cover exactly these lines and its content hash must
     * match the lines' current content. Anything else — moved lines,
     * edited content, no record — is not signed off. Never throws.
     */
    public boolean isSigned(int firstLine, int lastLine, List<String> lines) {
        if (lines == null) return false;
        Record record = recordFor(firstLine, lastLine);
        if (record == null) return false;
        return record.contentHash().equals(contentHash(lines, firstLine, lastLine));
    }

    /**
     * Sign a range: record who reviewed it, what they were asked, and
     * their answer. The range must be inside the file, the signer and
     * question must be non-blank, and the answer must be non-empty
     * (see {@link CodeExplainBack#acceptsAnswer}). Signing the same
     * range again replaces the old record. Returns false — and records
     * nothing — when any of that fails, or when the file is already at
     * the record cap. Never throws.
     */
    public boolean sign(int firstLine, int lastLine, List<String> lines, String signer,
                        String question, String answer) {
        if (lines == null || firstLine < 1 || lastLine < firstLine
                || lastLine > lines.size()) return false;
        if (signer == null || signer.isBlank()) return false;
        if (question == null || question.isBlank()) return false;
        if (!CodeExplainBack.acceptsAnswer(answer)) return false;
        if (recordFor(firstLine, lastLine) == null
                && records.size() >= MAX_RECORDS_PER_FILE) return false;
        records.removeIf(record -> record.firstLine() == firstLine
                && record.lastLine() == lastLine);
        records.add(new Record(firstLine, lastLine,
                contentHash(lines, firstLine, lastLine),
                cleanSigner(signer), System.currentTimeMillis(),
                cleanText(question, MAX_QUESTION_CHARS),
                cleanText(answer, MAX_ANSWER_CHARS)));
        records.sort(Comparator.comparingInt(Record::firstLine)
                .thenComparingInt(Record::lastLine));
        return true;
    }

    /** Rebuild from stored records. Bad records are skipped, never thrown. */
    public static CodeSignoff fromRecords(List<Record> stored) {
        var signoff = new CodeSignoff();
        if (stored == null) return signoff;
        for (Record record : stored) {
            if (record == null) continue;
            if (signoff.recordFor(record.firstLine(), record.lastLine()) != null) continue;
            if (signoff.records.size() >= MAX_RECORDS_PER_FILE) break;
            signoff.records.add(record);
        }
        signoff.records.sort(Comparator.comparingInt(Record::firstLine)
                .thenComparingInt(Record::lastLine));
        return signoff;
    }

    /**
     * Short hash of lines [firstLine, lastLine] (1-based, inclusive),
     * joined with newlines. Lines outside the file contribute nothing,
     * so the hash of an empty or out-of-range span is the hash of empty
     * text — deterministic, and it can never match a real record, which
     * is only ever signed over lines that exist.
     */
    public static String contentHash(List<String> lines, int firstLine, int lastLine) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            boolean first = true;
            if (lines != null) {
                for (int line = firstLine; line <= lastLine; line++) {
                    if (line < 1 || line > lines.size()) continue;
                    if (!first) digest.update((byte) '\n');
                    first = false;
                    digest.update(lines.get(line - 1).getBytes(StandardCharsets.UTF_8));
                }
            }
            var hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format("%02x", b));
            return hex.substring(0, HASH_CHARS);
        } catch (NoSuchAlgorithmException missing) {
            // SHA-256 ships in every JDK. If it is ever gone, fail loudly
            // rather than silently binding a sign-off to a weak hash.
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }

    /** A signer name is machine free text: one line, trimmed, capped. */
    static String cleanSigner(String signer) {
        String cleaned = signer.replaceAll("[\\r\\n\\t]", " ").trim();
        return cleaned.length() > MAX_SIGNER_CHARS
                ? cleaned.substring(0, MAX_SIGNER_CHARS).trim() : cleaned;
    }

    /** Question and answer text: trimmed and capped, newlines kept (the store escapes them). */
    static String cleanText(String text, int maxChars) {
        String cleaned = text.trim();
        return cleaned.length() > maxChars ? cleaned.substring(0, maxChars).trim() : cleaned;
    }
}
