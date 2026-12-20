// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The per-project provenance sidecar: provenance for every tracked file in
 * one project, as plain text. Pure logic — the editor side only reads and
 * writes the bytes.
 *
 * <p>Format (v1), one entry per line, tab-separated:</p>
 * <pre>
 * zew-provenance 1
 * src/sensor.c	12-18	AI_ACCEPTED	chatgpt
 * src/sensor.c	22	TYPED
 * </pre>
 * <p>Paths are project-relative with '/' separators. Only non-UNKNOWN
 * lines are stored — UNKNOWN is the default for every unrecorded line,
 * so an absent entry means unknown, never a claim. The source column is
 * present only for AI_ACCEPTED ranges and names the assistant.</p>
 *
 * <p>Fail closed, like the rest of the checker: a missing or corrupt
 * header means an empty store; a bad line is skipped and counted, never
 * allowed to break the rest. The store is bounded — a file that grows
 * past the limits stops taking new entries instead of growing without
 * limit. The sidecar lives in the project as {@code .zew-provenance};
 * it is never a source file, it is safe to delete (provenance becomes
 * UNKNOWN), and a team that does not want it versioned can ignore it.</p>
 */
public final class CodeProvenanceStore {
    /** Sidecar file name in the project root. */
    public static final String FILE_NAME = ".zew-provenance";
    /** A project store stops taking new files past this many. */
    public static final int MAX_FILES = 100;
    /** The whole sidecar stops growing past this many bytes. */
    public static final int MAX_BYTES = 256 * 1024;

    private static final String HEADER = "zew-provenance 1";

    /** What parsing produced, plus how many lines were skipped as corrupt. */
    public record Parsed(CodeProvenanceStore store, int skippedLines) {}

    private final Map<String, CodeProvenance> files = new LinkedHashMap<>();

    /** Provenance per project-relative path, in first-seen order. */
    public Map<String, CodeProvenance> files() {
        return Map.copyOf(files);
    }

    /** The provenance for one file, or an empty one when nothing is recorded. */
    public CodeProvenance forFile(String path) {
        return files.getOrDefault(path, CodeProvenance.empty());
    }

    /** Store (or replace) one file's provenance. Empty provenances are not stored. */
    public void put(String path, CodeProvenance provenance) {
        Objects.requireNonNull(path);
        if (provenance == null || provenance.isEmpty()) {
            files.remove(path);
            return;
        }
        if (!files.containsKey(path) && files.size() >= MAX_FILES) return;
        files.put(path, provenance);
    }

    public boolean isEmpty() {
        return files.isEmpty();
    }

    /** Serialise the whole store. Stops adding entries past the byte cap. */
    public String serialize() {
        var out = new StringBuilder(HEADER).append('\n');
        for (Map.Entry<String, CodeProvenance> file : files.entrySet()) {
            for (CodeProvenance.Range range : file.getValue().ranges()) {
                String line = file.getKey() + '\t' + range.firstLine()
                        + (range.lastLine() == range.firstLine() ? ""
                                : "-" + range.lastLine())
                        + '\t' + range.origin().name()
                        + (range.source().isEmpty() ? "" : "\t" + range.source())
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
        var store = new CodeProvenanceStore();
        if (text == null || text.length() > MAX_BYTES) return new Parsed(store, 0);
        String[] lines = text.split("\\R", -1);
        if (lines.length == 0 || !HEADER.equals(lines[0].trim())) return new Parsed(store, 0);
        int skipped = 0;
        Map<String, List<CodeProvenance.Range>> pending = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank()) continue;
            try {
                String[] parts = line.split("\t", -1);
                if (parts.length < 3 || parts.length > 4) { skipped++; continue; }
                String path = parts[0].trim();
                if (path.isEmpty() || path.contains("\\") || path.startsWith("/")
                        || hasDotDotSegment(path)) {
                    skipped++;
                    continue;
                }
                int[] span = parseSpan(parts[1].trim());
                if (span == null) { skipped++; continue; }
                CodeOrigin origin = CodeOrigin.fromStored(parts[2].trim());
                if (origin == CodeOrigin.UNKNOWN) { skipped++; continue; }
                String source = parts.length == 4 ? parts[3].trim() : "";
                if (origin != CodeOrigin.AI_ACCEPTED) source = "";
                pending.computeIfAbsent(path, k -> new ArrayList<>())
                        .add(new CodeProvenance.Range(span[0], span[1], origin, source));
            } catch (RuntimeException badLine) {
                skipped++;
            }
        }
        for (Map.Entry<String, List<CodeProvenance.Range>> file : pending.entrySet()) {
            if (store.files.size() >= MAX_FILES) break;
            store.files.put(file.getKey(), CodeProvenance.fromRanges(file.getValue()));
        }
        return new Parsed(store, skipped);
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
