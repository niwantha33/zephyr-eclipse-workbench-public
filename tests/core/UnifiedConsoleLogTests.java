// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.UnifiedConsoleLog;
import io.github.niwantha33.zew.core.UnifiedConsoleLog.Source;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Set;

public final class UnifiedConsoleLogTests {
    private static int checks;
    private static void yes(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    private static void rejects(Runnable action, String message) {
        try { action.run(); }
        catch (IllegalArgumentException | NullPointerException expected) { checks++; return; }
        throw new AssertionError(message);
    }

    public static void main(String[] args) {
        Instant t0 = Instant.parse("2026-12-12T12:00:00Z");
        var log = new UnifiedConsoleLog();

        // Transport chunks are not lines. Each source keeps its own partial.
        yes(log.accept(Source.RTT, "boot par", t0).isEmpty(), "RTT partial held");
        yes(log.accept(Source.UART, "uart one\r\nuart tw", t0.plusMillis(5)).size() == 1,
                "UART complete line only");
        var merged = log.accept(Source.RTT, "tial\nnext\n", t0.plusMillis(10));
        yes(merged.size() == 2 && merged.get(0).text().equals("boot partial")
                && merged.get(0).receivedAt().equals(t0), "RTT line uses first-chunk host time");
        yes(log.entries().stream().map(e -> e.source() + ":" + e.text()).toList()
                .equals(java.util.List.of("UART:uart one", "RTT:boot partial", "RTT:next")),
                "arrival order and source labels retained");
        yes(log.flushPartial(Source.UART).getFirst().text().equals("uart tw"),
                "capture end flushes partial");
        yes(log.flushPartial(Source.UART).isEmpty(), "partial flush is not repeated");

        // Search and source selection are display filters, never data loss.
        log.acceptLine(Source.DEBUG, "Error: target halted", t0.plusSeconds(1));
        yes(log.entries("ERROR", null).size() == 1, "case-insensitive search");
        yes(log.entries("", Set.of(Source.RTT)).size() == 2, "source filter");
        yes(log.entries("rtt", null).size() == 2, "source label search");
        yes(log.entries("", Set.of()).isEmpty(), "no selected sources shows no lines");
        yes(log.size() == 5, "filtering does not delete entries");

        // Target-controlled terminal escapes and controls cannot spoof display.
        log.acceptLine(Source.RTT, "\u001B[31mred\u001B[0m \u001B]0;fake title\u0007A\u0000B",
                t0.plusSeconds(2));
        String clean = log.entries().getLast().text();
        yes(clean.equals("red A\uFFFDB"), "ANSI/control text cleaned: " + clean);

        String rendered = log.render(log.entries("boot", null), ZoneId.of("UTC"));
        yes(rendered.equals("[12:00:00.000] [RTT] boot partial\n"),
                "render has host time and source: " + rendered);

        // Long lines split visibly instead of growing without bound.
        var longLog = new UnifiedConsoleLog();
        String longLine = "x".repeat(UnifiedConsoleLog.MAX_LINE_CHARS + 3);
        var split = longLog.accept(Source.UART, longLine + "\n", t0);
        yes(split.size() == 2 && split.get(0).continued() && !split.get(1).continued()
                && split.get(1).text().equals("xxx"), "long line split with continuation mark");
        yes(longLog.render(split, ZoneId.of("UTC")).contains("[line continued]"),
                "continuation is visible in export");

        // Ring buffer drops oldest first and reports exactly what was dropped.
        var bounded = new UnifiedConsoleLog(3, UnifiedConsoleLog.MAX_LINE_CHARS);
        for (int i = 1; i <= 5; i++) bounded.acceptLine(Source.DEBUG, "line " + i, t0.plusSeconds(i));
        yes(bounded.size() == 3 && bounded.droppedEntries() == 2
                && bounded.entries().getFirst().text().equals("line 3"),
                "entry bound drops oldest");
        bounded.clear();
        yes(bounded.size() == 0 && bounded.droppedEntries() == 0
                && bounded.flushPartial(Source.DEBUG).isEmpty(), "clear resets display state");

        rejects(() -> new UnifiedConsoleLog(0, UnifiedConsoleLog.MAX_LINE_CHARS),
                "zero entry bound rejected");
        rejects(() -> log.accept(Source.RTT, "x".repeat(UnifiedConsoleLog.MAX_CHUNK_CHARS + 1), t0),
                "oversize chunk rejected");
        rejects(() -> log.acceptLine(Source.RTT, "two\nlines", t0),
                "acceptLine rejects embedded break");
        rejects(() -> log.accept(null, "x", t0), "null source rejected");
        rejects(() -> log.accept(Source.RTT, null, t0), "null chunk rejected");
        rejects(() -> log.accept(Source.RTT, "x", null), "null time rejected");

        System.out.println("UnifiedConsoleLogTests PASS: " + checks + " checks");
    }
}
