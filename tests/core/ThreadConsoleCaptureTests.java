// SPDX-License-Identifier: Apache-2.0
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import io.github.niwantha33.zew.core.ThreadConsoleCapture;
import io.github.niwantha33.zew.core.UnifiedConsoleLog.Entry;
import io.github.niwantha33.zew.core.UnifiedConsoleLog.Source;
import io.github.niwantha33.zew.core.ZephyrThreadSnapshot;

/**
 * Synthetic unified-console entries only. No target was connected; the
 * thread-list lines follow Zephyr's printed shell format.
 */
public final class ThreadConsoleCaptureTests {
    private static int checks;
    private static long sequence;

    private ThreadConsoleCaptureTests() { }

    public static void main(String[] args) {
        capturesLatestTargetStreamOnly();
        workbenchLinesNeverFormASnapshot();
        continuedEntriesRejoinOneLine();
        oversizedConsoleKeepsNewestText();
        capturedTextParsesAsSnapshot();
        System.out.println("PASS ThreadConsoleCaptureTests " + checks);
    }

    private static void capturesLatestTargetStreamOnly() {
        Instant start = Instant.parse("2026-12-12T17:00:00Z");
        var entries = List.of(
                entry(Source.UART, "uart:~$ kernel thread list", start),
                entry(Source.UART, "Threads:", start.plusSeconds(1)),
                entry(Source.RTT, "Thread analyze:", start.plusSeconds(2)),
                entry(Source.RTT, "main : STACK: unused 100 usage 900 / 1000 (90 %)",
                        start.plusSeconds(3)),
                entry(Source.WORKBENCH, "RTT capture active", start.plusSeconds(4)));
        var capture = ThreadConsoleCapture.fromEntries(entries);
        check(capture.isPresent(), "capture present");
        check(capture.get().sourceLabel().equals("RTT"),
                "most recent target stream wins");
        check(!capture.get().text().contains("kernel thread list"),
                "older UART stream is not mixed in");
        check(capture.get().linesUsed() == 2, "only RTT lines used");
        check(capture.get().lastReceivedAt().equals(start.plusSeconds(3)),
                "provenance time is the newest line used");
        check(!capture.get().truncated(), "small capture is not truncated");
    }

    private static void workbenchLinesNeverFormASnapshot() {
        Instant start = Instant.parse("2026-12-12T17:00:00Z");
        check(ThreadConsoleCapture.fromEntries(List.of()).isEmpty(),
                "no entries means no capture");
        var ownWords = List.of(
                entry(Source.WORKBENCH, "Threads:", start),
                entry(Source.DEBUG, "Thread analyze:", start.plusSeconds(1)),
                entry(Source.RAM_CTF, "main : STACK: unused 1 usage 2 / 3 (66 %)",
                        start.plusSeconds(2)));
        check(ThreadConsoleCapture.fromEntries(ownWords).isEmpty(),
                "debug/workbench/CTF lines never form a snapshot");
        boolean refused = false;
        try {
            ThreadConsoleCapture.fromEntries(null);
        } catch (NullPointerException expected) {
            refused = true;
        }
        check(refused, "null entries refused");
    }

    private static void continuedEntriesRejoinOneLine() {
        Instant start = Instant.parse("2026-12-12T17:00:00Z");
        var entries = List.of(
                new Entry(++sequence, start, Source.UART,
                        "        stack size 2048, unused 992, usage 1056 /", true),
                entry(Source.UART, " 2048 (51 %)", start.plusSeconds(1)));
        var capture = ThreadConsoleCapture.fromEntries(entries);
        check(capture.isPresent(), "continued capture present");
        check(capture.get().text().equals(
                "        stack size 2048, unused 992, usage 1056 / 2048 (51 %)\n"),
                "split console line is rejoined without a fake break");
    }

    private static void oversizedConsoleKeepsNewestText() {
        Instant start = Instant.parse("2026-12-12T17:00:00Z");
        var entries = new ArrayList<Entry>();
        String filler = "x".repeat(1000);
        int lines = ZephyrThreadSnapshot.MAX_INPUT_CHARS / 1000 + 10;
        for (int i = 0; i < lines; i++) {
            entries.add(entry(Source.RTT, filler, start.plusSeconds(i)));
        }
        entries.add(entry(Source.RTT, "Threads:", start.plusSeconds(lines)));
        var capture = ThreadConsoleCapture.fromEntries(entries);
        check(capture.isPresent(), "oversized capture present");
        check(capture.get().truncated(), "oversized capture marked truncated");
        check(capture.get().text().length()
                        <= ZephyrThreadSnapshot.MAX_INPUT_CHARS,
                "capture stays inside the parser input limit");
        check(capture.get().text().endsWith("Threads:\n"),
                "newest text is kept");
        check(!capture.get().text().startsWith("x\n"),
                "cut lands on a line boundary, no half line invented");
    }

    private static void capturedTextParsesAsSnapshot() {
        Instant start = Instant.parse("2026-12-12T17:00:00Z");
        String[] printed = {
                "uart:~$ kernel thread list",
                "Scheduler: 12345 since last call",
                "Threads:",
                "*0x20001234 shell_uart",
                "        options: 0x0, priority: 14 timeout: 0",
                "        state: queued, entry: 0x8002651",
                "        stack size 2048, unused 992, usage 1056 / 2048 (51 %)",
                "",
                "0x20002340 idle",
                "        options: 0x1, priority: 15 timeout: 0",
                "        state: , entry: 0x8004001",
                "        stack size 1024, unused 900, usage 124 / 1024 (12 %)",
                "uart:~$ "};
        var entries = new ArrayList<Entry>();
        entries.add(entry(Source.WORKBENCH, "UART capture active", start));
        for (int i = 0; i < printed.length; i++) {
            entries.add(entry(Source.UART, printed[i], start.plusSeconds(i + 1)));
        }
        var capture = ThreadConsoleCapture.fromEntries(entries);
        check(capture.isPresent(), "shell capture present");
        var report = ZephyrThreadSnapshot.parse(capture.get().text());
        check(report.threads().size() == 2, "both threads parsed");
        check(report.threads().get(0).name().equals("shell_uart"),
                "current thread parsed from console text");
        check(report.threads().get(0).current(), "current marker kept");
        check(report.threads().get(1).state()
                        == ZephyrThreadSnapshot.State.UNKNOWN,
                "blank idle state stays not-in-capture");
    }

    private static Entry entry(Source source, String text, Instant at) {
        return new Entry(++sequence, at, source, text, false);
    }

    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) {
            throw new AssertionError("FAILED: " + label);
        }
    }
}
