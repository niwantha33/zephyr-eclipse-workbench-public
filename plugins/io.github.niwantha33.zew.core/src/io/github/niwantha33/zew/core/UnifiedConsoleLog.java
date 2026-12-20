// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Bounded, source-labelled merge of text already received by existing
 * transports. This class does not connect to a target or invent timestamps:
 * callers supply the host receive time for every chunk.
 */
public final class UnifiedConsoleLog {
    public enum Source {
        RTT("RTT"),
        UART("UART"),
        DEBUG("Debug"),
        RAM_CTF("RAM CTF"),
        WORKBENCH("Workbench");

        private final String label;
        Source(String label) { this.label = label; }
        public String label() { return label; }
    }

    public record Entry(long sequence, Instant receivedAt, Source source, String text,
                        boolean continued) {
        public Entry {
            Objects.requireNonNull(receivedAt, "receivedAt");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(text, "text");
        }
    }

    public static final int DEFAULT_MAX_ENTRIES = 5_000;
    public static final int DEFAULT_MAX_CHARS = 1_000_000;
    public static final int MAX_LINE_CHARS = 8_192;
    public static final int MAX_CHUNK_CHARS = 262_144;

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.ROOT);

    private final int maxEntries;
    private final int maxChars;
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private final EnumMap<Source, StringBuilder> partials = new EnumMap<>(Source.class);
    private final EnumMap<Source, Instant> partialTimes = new EnumMap<>(Source.class);
    private long nextSequence = 1;
    private long droppedEntries;
    private long droppedChars;
    private int retainedChars;

    public UnifiedConsoleLog() {
        this(DEFAULT_MAX_ENTRIES, DEFAULT_MAX_CHARS);
    }

    public UnifiedConsoleLog(int maxEntries, int maxChars) {
        if (maxEntries < 1 || maxEntries > 100_000)
            throw new IllegalArgumentException("Console entry limit is outside the supported range.");
        if (maxChars < MAX_LINE_CHARS || maxChars > 16_000_000)
            throw new IllegalArgumentException("Console character limit is outside the supported range.");
        this.maxEntries = maxEntries;
        this.maxChars = maxChars;
        for (Source source : Source.values()) partials.put(source, new StringBuilder());
    }

    /**
     * Add one transport chunk. Chunk boundaries are not line boundaries, so
     * an unfinished final line stays with its own source until more text or
     * {@link #flushPartial(Source)} arrives.
     */
    public synchronized List<Entry> accept(Source source, String chunk, Instant receivedAt) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(chunk, "chunk");
        Objects.requireNonNull(receivedAt, "receivedAt");
        if (chunk.length() > MAX_CHUNK_CHARS)
            throw new IllegalArgumentException("Console chunk exceeds the bounded input limit.");

        StringBuilder partial = partials.get(source);
        if (partial.isEmpty()) partialTimes.put(source, receivedAt);
        var completed = new ArrayList<Entry>();
        int start = 0;
        for (int i = 0; i < chunk.length(); i++) {
            char c = chunk.charAt(i);
            if (c != '\n' && c != '\r') continue;
            appendBounded(source, chunk.substring(start, i), receivedAt, completed);
            emit(source, false, completed);
            if (c == '\r' && i + 1 < chunk.length() && chunk.charAt(i + 1) == '\n') i++;
            start = i + 1;
            if (start < chunk.length()) partialTimes.put(source, receivedAt);
        }
        if (start < chunk.length()) {
            if (partial.isEmpty()) partialTimes.put(source, receivedAt);
            appendBounded(source, chunk.substring(start), receivedAt, completed);
        }
        return List.copyOf(completed);
    }

    /** Add text that the caller already knows is one complete line. */
    public synchronized List<Entry> acceptLine(Source source, String line, Instant receivedAt) {
        Objects.requireNonNull(line, "line");
        if (line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0)
            throw new IllegalArgumentException("A console line must not contain a line break.");
        return accept(source, line + "\n", receivedAt);
    }

    /** Publish an unfinished line, for example when a capture ends. */
    public synchronized List<Entry> flushPartial(Source source) {
        Objects.requireNonNull(source, "source");
        if (partials.get(source).isEmpty()) return List.of();
        var completed = new ArrayList<Entry>();
        emit(source, true, completed);
        return List.copyOf(completed);
    }

    public synchronized List<Entry> entries() {
        return List.copyOf(entries);
    }

    /**
     * Case-insensitive text search. A null source set means all sources; an
     * empty set means no sources, matching every source toggle being off.
     */
    public synchronized List<Entry> entries(String search, Set<Source> sources) {
        String needle = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        Set<Source> selected = sources == null ? Set.of(Source.values()) : Set.copyOf(sources);
        return entries.stream()
                .filter(entry -> selected.contains(entry.source()))
                .filter(entry -> needle.isEmpty()
                        || entry.text().toLowerCase(Locale.ROOT).contains(needle)
                        || entry.source().label().toLowerCase(Locale.ROOT).contains(needle))
                .toList();
    }

    public synchronized void clear() {
        entries.clear();
        retainedChars = 0;
        droppedEntries = 0;
        droppedChars = 0;
        for (StringBuilder partial : partials.values()) partial.setLength(0);
        partialTimes.clear();
    }

    public synchronized long droppedEntries() { return droppedEntries; }
    public synchronized long droppedChars() { return droppedChars; }
    public synchronized int size() { return entries.size(); }

    public String render(List<Entry> selected, ZoneId zone) {
        Objects.requireNonNull(selected, "selected");
        Objects.requireNonNull(zone, "zone");
        var out = new StringBuilder();
        for (Entry entry : selected) {
            out.append('[').append(TIME.format(entry.receivedAt().atZone(zone))).append("] [")
                    .append(entry.source().label()).append("] ").append(entry.text());
            if (entry.continued()) out.append(" [line continued]");
            out.append('\n');
        }
        return out.toString();
    }

    private void appendBounded(Source source, String text, Instant receivedAt,
                               List<Entry> completed) {
        StringBuilder partial = partials.get(source);
        int offset = 0;
        while (offset < text.length()) {
            if (partial.isEmpty()) partialTimes.put(source, receivedAt);
            int room = MAX_LINE_CHARS - partial.length();
            int count = Math.min(room, text.length() - offset);
            partial.append(text, offset, offset + count);
            offset += count;
            if (partial.length() == MAX_LINE_CHARS && offset < text.length())
                emit(source, true, completed);
        }
    }

    private void emit(Source source, boolean continued, List<Entry> completed) {
        StringBuilder partial = partials.get(source);
        Instant receivedAt = partialTimes.remove(source);
        if (receivedAt == null) receivedAt = Instant.EPOCH;
        String clean = clean(partial.toString());
        partial.setLength(0);
        Entry entry = new Entry(nextSequence++, receivedAt, source, clean, continued);
        entries.addLast(entry);
        retainedChars += clean.length();
        completed.add(entry);
        while (entries.size() > maxEntries || retainedChars > maxChars) {
            Entry dropped = entries.removeFirst();
            retainedChars -= dropped.text().length();
            droppedEntries++;
            droppedChars += dropped.text().length();
        }
    }

    /**
     * Target text is untrusted display data. Remove terminal escape sequences
     * and replace other control characters so a log cannot spoof the console.
     * Raw capture files remain the byte-for-byte evidence.
     */
    static String clean(String text) {
        var out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == 0x1B) {
                i = skipEscape(text, i);
                continue;
            }
            if (c == '\t' || !Character.isISOControl(c)) out.append(c);
            else out.append('\uFFFD');
        }
        return out.toString();
    }

    private static int skipEscape(String text, int escape) {
        if (escape + 1 >= text.length()) return escape;
        char kind = text.charAt(escape + 1);
        if (kind == '[') { // CSI ... final byte 0x40..0x7e
            int i = escape + 2;
            while (i < text.length()) {
                char c = text.charAt(i);
                if (c >= 0x40 && c <= 0x7e) return i;
                i++;
            }
            return text.length() - 1;
        }
        if (kind == ']') { // OSC ... BEL or ESC backslash
            int i = escape + 2;
            while (i < text.length()) {
                char c = text.charAt(i);
                if (c == 0x07) return i;
                if (c == 0x1B && i + 1 < text.length() && text.charAt(i + 1) == '\\')
                    return i + 1;
                i++;
            }
            return text.length() - 1;
        }
        return escape + 1;
    }
}
