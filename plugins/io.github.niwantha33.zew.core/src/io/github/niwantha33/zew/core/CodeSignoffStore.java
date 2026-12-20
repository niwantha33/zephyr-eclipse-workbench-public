// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The per-project sign-off sidecar: sign-off records for every file in
 * one project, as plain text. Pure logic — the editor side only reads
 * and writes the bytes. It mirrors {@link CodeProvenanceStore} on
 * purpose: same project-root sidecar idea, same fail-closed parsing,
 * same bounds.
 *
 * <p>Format (v1), one record per line, tab-separated:</p>
 * <pre>
 * zew-signoff 1
 * src/sensor.c	12-18	a1b2c3d4e5f6a7b8	niwantha	1796550000000	What happens if spi_transfer fails here?	Because the driver retries twice, then reports -EIO.
 * </pre>
 * <p>Columns: project-relative path, line span, 16-hex content hash,
 * signer, signed-at epoch millis, explain-back question, explain-back
 * answer. The question and answer are escaped (backslash, tab, newline,
 * carriage return), so a one-line answer that mentions a tab still
 * round-trips. Paths are project-relative with '/' separators.</p>
 *
 * <p>Fail closed, like the rest of the checker: a missing or corrupt
 * header means an empty store; a bad line is skipped and counted, never
 * allowed to break the rest. The store is bounded — a file that grows
 * past the limits stops taking new entries instead of growing without
 * limit. The sidecar lives in the project as {@code .zew-signoff}; it
 * is never a source file, it is safe to delete (every range becomes
 * unsigned again), and a team that does not want it versioned can
 * ignore it.</p>
 */
public final class CodeSignoffStore {
    /** Sidecar file name in the project root. */
    public static final String FILE_NAME = ".zew-signoff";
    /** A project store stops taking new files past this many. */
    public static final int MAX_FILES = 100;
    /** The whole sidecar stops growing past this many bytes. */
    public static final int MAX_BYTES = 256 * 1024;

    private static final String HEADER = "zew-signoff 1";

    /** What parsing produced, plus how many lines were skipped as corrupt. */
    public record Parsed(CodeSignoffStore store, int skippedLines) {}

    private final Map<String, CodeSignoff> files = new LinkedHashMap<>();

    /** Sign-offs per project-relative path, in first-seen order. */
    public Map<String, CodeSignoff> files() {
        return Map.copyOf(files);
    }

    /** The sign-offs for one file, or empty ones when nothing is recorded. */
    public CodeSignoff forFile(String path) {
        return files.getOrDefault(path, CodeSignoff.empty());
    }

    /** Store (or replace) one file's sign-offs. Empty sign-offs are not stored. */
    public void put(String path, CodeSignoff signoff) {
        Objects.requireNonNull(path);
        if (signoff == null || signoff.isEmpty()) {
            files.remove(path);
            return;
        }
        if (!files.containsKey(path) && files.size() >= MAX_FILES) return;
        files.put(path, signoff);
    }

    public boolean isEmpty() {
        return files.isEmpty();
    }

    /** Serialise the whole store. Stops adding entries past the byte cap. */
    public String serialize() {
        var out = new StringBuilder(HEADER).append('\n');
        for (Map.Entry<String, CodeSignoff> file : files.entrySet()) {
            for (CodeSignoff.Record record : file.getValue().records()) {
                String line = file.getKey() + '\t' + record.firstLine()
                        + (record.lastLine() == record.firstLine() ? ""
                                : "-" + record.lastLine())
                        + '\t' + record.contentHash()
                        + '\t' + escape(record.signer())
                        + '\t' + record.signedAtMillis()
                        + '\t' + escape(record.question())
                        + '\t' + escape(record.answer())
                        + '\n';
                if (out.length() + line.length() > MAX_BYTES) return out.toString();
                out.append(line);
            }
        }
        return out.toString();
    }

    /**
     * Parse sidecar text. A missing or corrupt header, null input, or text
     * over the byte cap yields an empty store; bad lines are skipped and
     * counted. Never throws.
     */
    public static Parsed parse(String text) {
        var store = new CodeSignoffStore();
        if (text == null || text.length() > MAX_BYTES) return new Parsed(store, 0);
        String[] lines = text.split("\\R", -1);
        if (lines.length == 0 || !HEADER.equals(lines[0].trim())) return new Parsed(store, 0);
        int skipped = 0;
        Map<String, List<CodeSignoff.Record>> pending = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank()) continue;
            try {
                String[] parts = line.split("\t", -1);
                if (parts.length != 7) { skipped++; continue; }
                String path = parts[0].trim();
                if (path.isEmpty() || path.contains("\\") || path.startsWith("/")
                        || hasDotDotSegment(path)) {
                    skipped++;
                    continue;
                }
                int[] span = parseSpan(parts[1].trim());
                if (span == null) { skipped++; continue; }
                String hash = parts[2].trim();
                if (!hash.matches("[0-9a-f]{" + CodeSignoff.HASH_CHARS + "}")) {
                    skipped++;
                    continue;
                }
                String signer = unescape(parts[3]);
                if (signer == null || signer.isBlank()
                        || signer.length() > CodeSignoff.MAX_SIGNER_CHARS) {
                    skipped++;
                    continue;
                }
                long signedAt;
                try {
                    signedAt = Long.parseLong(parts[4].trim());
                    if (signedAt < 0) { skipped++; continue; }
                } catch (NumberFormatException notANumber) {
                    skipped++;
                    continue;
                }
                String question = unescape(parts[5]);
                String answer = unescape(parts[6]);
                if (question == null || question.isBlank() || answer == null
                        || answer.isBlank()) {
                    skipped++;
                    continue;
                }
                pending.computeIfAbsent(path, k -> new ArrayList<>())
                        .add(new CodeSignoff.Record(span[0], span[1], hash, signer.trim(),
                                signedAt, question.trim(), answer.trim()));
            } catch (RuntimeException badLine) {
                skipped++;
            }
        }
        for (Map.Entry<String, List<CodeSignoff.Record>> file : pending.entrySet()) {
            if (store.files.size() >= MAX_FILES) {
                // Whole files past the cap are dropped; count their records as skipped.
                skipped += file.getValue().size();
                continue;
            }
            CodeSignoff signoff = CodeSignoff.fromRecords(file.getValue());
            skipped += Math.max(0, file.getValue().size() - signoff.records().size());
            if (!signoff.isEmpty()) store.files.put(file.getKey(), signoff);
        }
        return new Parsed(store, skipped);
    }

    /** Escape backslash, tab, newline and carriage return for one column. */
    public static String escape(String text) {
        var out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '\t' -> out.append("\\t");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /** Undo {@link #escape}. Returns null when an escape sequence is malformed. */
    public static String unescape(String text) {
        var out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (i + 1 >= text.length()) return null;
            char next = text.charAt(++i);
            switch (next) {
                case '\\' -> out.append('\\');
                case 't' -> out.append('\t');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                default -> { return null; }
            }
        }
        return out.toString();
    }

    /** A path that climbs out of the project (".." segments) is rejected. */
    private static boolean hasDotDotSegment(String path) {
        for (String segment : path.split("/", -1)) {
            if ("..".equals(segment)) return true;
        }
        return false;
    }

    private static int[] parseSpan(String span) {
        try {
            int dash = span.indexOf('-');
            if (dash < 0) {
                int line = Integer.parseInt(span);
                return line >= 1 ? new int[]{line, line} : null;
            }
            int first = Integer.parseInt(span.substring(0, dash));
            int last = Integer.parseInt(span.substring(dash + 1));
            return first >= 1 && last >= first ? new int[]{first, last} : null;
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }
}
