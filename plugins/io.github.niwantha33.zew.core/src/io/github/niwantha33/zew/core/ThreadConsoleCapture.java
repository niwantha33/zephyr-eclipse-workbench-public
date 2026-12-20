// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import io.github.niwantha33.zew.core.UnifiedConsoleLog.Entry;
import io.github.niwantha33.zew.core.UnifiedConsoleLog.Source;

/**
 * One-click capture of Zephyr thread text from the unified console.
 *
 * <p>This is deliberately not a live target read. The Workbench still has
 * no safe, vendor-neutral reader for the kernel thread structures of a
 * halted debug session: the {@code k_thread} layout changes with Zephyr
 * version and configuration, and guessing offsets could show wrong thread
 * data labelled as live truth. What does exist is the unified console,
 * which already receives target-printed text over RTT and UART capture.
 * When the firmware prints {@code kernel thread list} output or Thread
 * Analyzer output into that console, this class lifts the text out so the
 * Zephyr Threads view can parse it without copy and paste.
 *
 * <p>Only target-printed sources count: RTT and UART. Debug-server and
 * Workbench lines are the Workbench talking about itself, so they are
 * excluded; our own messages must never form a fake snapshot. Only one
 * stream is used, the one that printed most recently, so two streams can
 * never mix into a snapshot that never existed at one moment. The result
 * is bounded to the snapshot parser's input limit, keeping the newest
 * text, and the caller must label it with its source and receive time:
 * it is a snapshot of what Zephyr printed, not a live board read.
 */
public final class ThreadConsoleCapture {
    private ThreadConsoleCapture() { }

    /**
     * Console text ready for {@link ZephyrThreadSnapshot#parse(String)},
     * with the provenance the view must show beside it.
     *
     * @param text target-printed lines from one stream, newest last
     * @param sourceLabel plain stream name, for example {@code RTT}
     * @param lastReceivedAt host receive time of the newest line used
     * @param linesUsed number of console lines the text was built from
     * @param truncated true when older console text was dropped to stay
     *        inside the snapshot parser's input limit
     */
    public record Capture(String text, String sourceLabel,
            Instant lastReceivedAt, int linesUsed, boolean truncated) {
        public Capture {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(sourceLabel, "sourceLabel");
            Objects.requireNonNull(lastReceivedAt, "lastReceivedAt");
            if (text.isEmpty() || linesUsed <= 0) {
                throw new IllegalArgumentException(
                        "A console capture needs at least one line.");
            }
        }
    }

    /**
     * Build a capture from unified-console entries in arrival order.
     * Returns empty when no RTT or UART line has been received, so the
     * caller can say plainly that there is nothing to capture yet instead
     * of parsing Workbench messages as if the target printed them.
     */
    public static Optional<Capture> fromEntries(List<Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        Source stream = null;
        for (Entry entry : entries) {
            Objects.requireNonNull(entry, "entry");
            if (isTargetPrinted(entry.source())) {
                stream = entry.source();
            }
        }
        if (stream == null) {
            return Optional.empty();
        }
        var text = new StringBuilder();
        Instant lastReceivedAt = null;
        int linesUsed = 0;
        for (Entry entry : entries) {
            if (entry.source() != stream) {
                continue;
            }
            text.append(entry.text());
            if (!entry.continued()) {
                text.append('\n');
            }
            lastReceivedAt = entry.receivedAt();
            linesUsed++;
        }
        boolean truncated = false;
        if (text.length() > ZephyrThreadSnapshot.MAX_INPUT_CHARS) {
            // Keep the newest text: the parser shows the latest complete
            // snapshot in a log, and the newest snapshot is at the end.
            // Cut at a line boundary so no half line is invented.
            int cut = text.length() - ZephyrThreadSnapshot.MAX_INPUT_CHARS;
            int newline = text.indexOf("\n", cut);
            text.delete(0, newline < 0 ? text.length() : newline + 1);
            truncated = true;
        }
        if (text.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Capture(text.toString(), stream.label(),
                lastReceivedAt, linesUsed, truncated));
    }

    private static boolean isTargetPrinted(Source source) {
        return source == Source.RTT || source == Source.UART;
    }
}
