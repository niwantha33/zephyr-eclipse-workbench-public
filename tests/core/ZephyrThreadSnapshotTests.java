// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.ZephyrThreadSnapshot;
import io.github.niwantha33.zew.core.ZephyrThreadSnapshot.Report;
import io.github.niwantha33.zew.core.ZephyrThreadSnapshot.Source;
import io.github.niwantha33.zew.core.ZephyrThreadSnapshot.State;
import io.github.niwantha33.zew.core.ZephyrThreadSnapshot.ThreadInfo;

/**
 * Synthetic Zephyr shell / Thread Analyzer captures only. No target was
 * connected; the record shapes follow Zephyr's printed formats, including
 * a blank idle state and a name containing spaces.
 */
public final class ZephyrThreadSnapshotTests {
    private static int checks;

    private ZephyrThreadSnapshotTests() { }

    public static void main(String[] args) {
        shellListParsesEveryField();
        analyzerParsesWithoutInventingState();
        latestSnapshotWins();
        malformedRecordsFailClosed();
        boundsAreEnforced();
        System.out.println("PASS ZephyrThreadSnapshotTests " + checks);
    }

    private static void shellListParsesEveryField() {
        String capture = """
                uart:~$ kernel thread list
                Scheduler: 12345 since last call
                Threads:
                *0x20001234 shell_uart
                        options: 0x0, priority: 14 timeout: 0
                        state: queued, entry: 0x8002651
                        stack size 2048, unused 992, usage 1056 / 2048 (51 %)

                0x20002340 sensor worker
                        options: 0x10, priority: -2 timeout: 500
                        state: pending, entry: 0x8003001
                        Total execution cycles: 1534033 (12 %)
                        stack size 1024, unused 64, usage 960 / 1024 (94 %)

                0x20003450 idle 00
                        options: 0x0, priority: 15 timeout: 0
                        state:, entry: 0x8004001
                        stack size 512, unused 320, usage 192 / 512 (38 %)
                """;
        Report report = ZephyrThreadSnapshot.parse(capture);
        check(report.source() == Source.KERNEL_THREAD_LIST, "shell source");
        check(report.threads().size() == 3, "three threads");

        ThreadInfo shell = report.threads().get(0);
        check(shell.current(), "star marks current thread");
        check(shell.state() == State.CURRENT, "current state");
        check(shell.priority() == 14, "shell priority");
        check("0x8002651".equals(shell.entry()), "shell entry");
        check(shell.stackSize() == 2048 && shell.stackUnused() == 992
                && shell.stackUsed() == 1056 && shell.stackPercent() == 51,
                "shell stack figures");

        ThreadInfo sensor = report.threads().get(1);
        check("sensor worker".equals(sensor.name()), "name with spaces");
        check(sensor.state() == State.WAITING, "pending means waiting");
        check(sensor.priority() == -2, "cooperative priority");
        check(sensor.timeout() == 500, "timeout kept");
        check(sensor.options() == 0x10, "options kept");
        check(sensor.cpuCycles() == 1534033 && sensor.cpuPercent() == 12,
                "execution cycles kept");
        check(sensor.stackNearlyFull() && !sensor.stackCritical(),
                "94 percent is nearly full, not critical");
        check(sensor.attentionNote().contains("nearly full"),
                "plain stack warning");
        check(sensor.attentionNote().contains("blocked"),
                "plain blocked warning");

        ThreadInfo idle = report.threads().get(2);
        check(idle.state() == State.UNKNOWN,
                "blank idle state stays unknown, never guessed");
        check(report.summary().contains("1 waiting (blocked)"),
                "summary counts waiting threads");
        check(report.summary().contains("1 stack nearly full"),
                "summary counts nearly full stacks");
    }

    private static void analyzerParsesWithoutInventingState() {
        String capture = """
                Thread analyze:
                main         : STACK: unused 612 usage 412 / 1024 (40 %); CPU: 12 %
                               : Total CPU cycles used: 9999
                               : PRIORITY: -8
                sysworkq     : STACK: unused 20 usage 1004 / 1024 (98 %)
                """;
        Report report = ZephyrThreadSnapshot.parse(capture);
        check(report.source() == Source.THREAD_ANALYZER, "analyzer source");
        check(report.threads().size() == 2, "two analyzer threads");
        ThreadInfo main = report.threads().get(0);
        check(main.priority() == -8, "analyzer priority when printed");
        check(main.cpuPercent() == 12 && main.cpuCycles() == 9999,
                "analyzer CPU figures");
        check(main.state() == State.UNKNOWN && main.address() == null
                && main.entry() == null,
                "analyzer state/address/entry stay unknown");
        ThreadInfo workq = report.threads().get(1);
        check(workq.priority() == null, "missing priority stays unknown");
        check(workq.stackCritical(), "98 percent is critical");
        check(workq.attentionNote().contains("almost full"),
                "plain critical warning");
    }

    private static void latestSnapshotWins() {
        String capture = """
                Threads:
                0x20001000 old_thread
                        options: 0x0, priority: 5 timeout: 0
                        state: queued, entry: 0x8001001
                        stack size 512, unused 256, usage 256 / 512 (50 %)
                Threads:
                0x20002000 new_thread
                        options: 0x0, priority: 6 timeout: 0
                        state: suspended, entry: 0x8002001
                        stack size 512, unused 256, usage 256 / 512 (50 %)
                """;
        Report report = ZephyrThreadSnapshot.parse(capture);
        check(report.threads().size() == 1, "snapshots are not merged");
        check("new_thread".equals(report.threads().get(0).name()),
                "latest snapshot wins");
        check(report.threads().get(0).state() == State.SUSPENDED,
                "suspended state");
    }

    private static void malformedRecordsFailClosed() {
        expectFailure("", "empty input");
        expectFailure("hello world\nno threads here\n", "no records");
        expectFailure("""
                Threads:
                0x20001000 broken
                        options: 0x0, priority: 5 timeout: 0
                """, "truncated record");
        expectFailure("""
                Threads:
                0x20001000 broken
                        options: 0x0, priority: 5 timeout: 0
                        state: queued, entry: 0x8001001
                        stack size 512, unused 900, usage 256 / 512 (50 %)
                """, "unused larger than stack");
        expectFailure("""
                Threads:
                0x20001000 broken
                        options: 0x0, priority: 5000 timeout: 0
                        state: queued, entry: 0x8001001
                """, "unbelievable priority");
        expectFailure("Thread analyze:\nnothing follows\n",
                "analyzer header without records");
        expectFailure("Threads:\n0x20001000 bad\u0000name\n", "NUL byte");
    }

    private static void boundsAreEnforced() {
        expectFailure("x".repeat(ZephyrThreadSnapshot.MAX_INPUT_CHARS + 1),
                "oversized input");
        expectFailure("x".repeat(ZephyrThreadSnapshot.MAX_LINE_CHARS + 1),
                "oversized line");

        StringBuilder many = new StringBuilder("Threads:\n");
        for (int i = 0; i <= ZephyrThreadSnapshot.MAX_THREADS; i++) {
            many.append(String.format(
                    "0x%08x t%d%n options: 0x0, priority: 1 timeout: 0%n"
                            + " state: queued, entry: 0x8001001%n",
                    0x20000000 + i * 16, i));
        }
        expectFailure(many.toString(), "too many threads");

        // ANSI colour codes from a terminal capture are stripped.
        Report coloured = ZephyrThreadSnapshot.parse(
                "\u001B[1;32mThreads:\u001B[0m\n"
                        + "0x20001000 worker\n"
                        + " options: 0x0, priority: 1 timeout: 0\n"
                        + " state: sleeping, entry: 0x8001001\n");
        check(coloured.threads().get(0).state() == State.SLEEPING,
                "ANSI codes stripped, sleeping state");
        check(coloured.threads().get(0).stackSize() == null,
                "missing stack line stays unknown");
    }

    private static void expectFailure(String input, String label) {
        checks++;
        try {
            ZephyrThreadSnapshot.parse(input);
        } catch (IllegalArgumentException expected) {
            if (expected.getMessage() == null
                    || expected.getMessage().isBlank()) {
                throw new AssertionError(label + ": failure needs a reason");
            }
            return;
        }
        throw new AssertionError(label + ": expected rejection");
    }

    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) {
            throw new AssertionError("Failed: " + label);
        }
    }
}
