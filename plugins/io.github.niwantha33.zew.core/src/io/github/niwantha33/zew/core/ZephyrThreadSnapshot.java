// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A bounded, offline snapshot of Zephyr threads.
 *
 * <p>The Workbench does not currently expose a safe, vendor-neutral live
 * memory reader for a halted debug session, so this parser deliberately
 * works from text Zephyr itself printed: the kernel shell thread list
 * ({@code kernel thread list} in newer Zephyr, {@code kernel threads} in
 * older Zephyr) or Thread Analyzer output. It never invents a state,
 * priority, stack figure or entry point that the capture did not contain.
 *
 * <p>Target output is untrusted input. Parsing is size-capped, line-capped,
 * thread-count-capped and fail-closed: a malformed thread record rejects the
 * whole snapshot with a plain reason instead of showing half a table as if
 * it were complete. No network access and no file or configuration writes
 * happen here.
 */
public final class ZephyrThreadSnapshot {
    /** Largest snapshot accepted, in characters. */
    public static final int MAX_INPUT_CHARS = 1024 * 1024;
    /** Largest number of threads accepted in one snapshot. */
    public static final int MAX_THREADS = 512;
    /** Largest single line accepted, in characters. */
    public static final int MAX_LINE_CHARS = 4096;
    /** Largest thread name accepted, in characters. */
    public static final int MAX_NAME_CHARS = 128;
    /** Stack use at or above this percentage is called nearly full. */
    public static final int STACK_WARNING_PERCENT = 85;
    /** Stack use at or above this percentage is called critical. */
    public static final int STACK_CRITICAL_PERCENT = 95;

    private static final Pattern ANSI_ESCAPE =
            Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    private static final Pattern SHELL_HEADER =
            Pattern.compile("^\\s*Scheduler:\\s*.*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHELL_THREADS_HEADER =
            Pattern.compile("^\\s*Threads:\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANALYZER_HEADER =
            Pattern.compile("^\\s*Thread analyze:\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHELL_RECORD = Pattern.compile(
            "^\\s*(\\*)?\\s*(0x[0-9a-fA-F]+)(?:\\s+(.+?))?\\s*$");
    private static final Pattern SHELL_OPTIONS = Pattern.compile(
            "^\\s*options:\\s*(0x[0-9a-fA-F]+)\\s*,?\\s*priority:\\s*(-?\\d+)"
                    + "\\s*,?\\s*timeout:\\s*(-?\\d+)\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SHELL_STATE = Pattern.compile(
            "^\\s*state:\\s*(.*?)(?:,\\s*entry:\\s*(0x[0-9a-fA-F]+))?\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SHELL_CYCLES = Pattern.compile(
            "^\\s*Total execution cycles:\\s*(\\d+)"
                    + "(?:\\s*\\(\\s*(\\d+)\\s*%\\s*\\))?\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SHELL_STACK = Pattern.compile(
            "^\\s*stack size\\s+(\\d+)\\s*,\\s*unused\\s+(\\d+)"
                    + "\\s*,\\s*usage\\s+(\\d+)\\s*/\\s*(\\d+)"
                    + "\\s*\\(\\s*(\\d+)\\s*%\\s*\\)\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ANALYZER_RECORD = Pattern.compile(
            "^\\s*(.+?)\\s*:\\s*STACK:\\s*unused\\s+(\\d+)"
                    + "\\s+usage\\s+(\\d+)\\s*/\\s*(\\d+)"
                    + "\\s*\\(\\s*(\\d+)\\s*%\\s*\\)"
                    + "(?:\\s*;\\s*CPU:\\s*(\\d+)\\s*%)?\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ANALYZER_CYCLES = Pattern.compile(
            "^\\s*:\\s*Total CPU cycles used:\\s*(\\d+)\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ANALYZER_PRIORITY = Pattern.compile(
            "^\\s*:\\s*PRIORITY:\\s*(-?\\d+)\\s*$",
            Pattern.CASE_INSENSITIVE);

    private ZephyrThreadSnapshot() { }

    /** Which Zephyr text format produced the snapshot. */
    public enum Source {
        KERNEL_THREAD_LIST("kernel thread list / kernel threads"),
        THREAD_ANALYZER("Thread Analyzer");

        private final String label;

        Source(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Plain thread state, derived only from words Zephyr printed. */
    public enum State {
        CURRENT("Current"),
        READY("Ready"),
        WAITING("Waiting (blocked)"),
        SLEEPING("Sleeping"),
        SUSPENDED("Suspended"),
        DEAD("Dead"),
        UNKNOWN("Not in capture");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * One thread exactly as far as the capture proves it. Nullable fields
     * mean "the capture did not say", never zero and never a guess.
     */
    public record ThreadInfo(
            String name,
            String address,
            boolean current,
            Integer priority,
            String rawState,
            State state,
            String entry,
            Long timeout,
            Long options,
            Long stackSize,
            Long stackUnused,
            Long stackUsed,
            Integer stackPercent,
            Long cpuCycles,
            Integer cpuPercent) {

        /** True when the reported stack use needs attention. */
        public boolean stackNearlyFull() {
            return stackPercent != null && stackPercent >= STACK_WARNING_PERCENT;
        }

        /** True when the reported stack use is critical. */
        public boolean stackCritical() {
            return stackPercent != null && stackPercent >= STACK_CRITICAL_PERCENT;
        }

        /**
         * One plain sentence explaining what to look at first, or an empty
         * string when nothing in the capture stands out.
         */
        public String attentionNote() {
            List<String> notes = new ArrayList<>();
            if (stackCritical()) {
                notes.add("Stack almost full (" + stackPercent
                        + "% used) — this thread may overflow its stack.");
            } else if (stackNearlyFull()) {
                notes.add("Stack nearly full (" + stackPercent
                        + "% used) — check this thread's stack size.");
            }
            switch (state) {
                case WAITING -> notes.add(
                        "Waiting for something (blocked) — check what it waits on.");
                case SUSPENDED -> notes.add(
                        "Suspended — it will not run until something resumes it.");
                case DEAD -> notes.add("Dead — this thread has finished.");
                default -> { }
            }
            return String.join(" ", notes);
        }
    }

    /** A parsed snapshot: source, threads in capture order, and warnings. */
    public record Report(Source source, List<ThreadInfo> threads,
                         List<String> warnings) {
        public Report {
            threads = List.copyOf(threads);
            warnings = List.copyOf(warnings);
        }

        public long count(State state) {
            return threads.stream().filter(t -> t.state() == state).count();
        }

        public long nearlyFullStacks() {
            return threads.stream().filter(ThreadInfo::stackNearlyFull).count();
        }

        /** Short plain summary for the top of the view. */
        public String summary() {
            StringBuilder out = new StringBuilder();
            out.append(threads.size())
                    .append(threads.size() == 1 ? " thread" : " threads")
                    .append(" from ").append(source.label()).append('.');
            long waiting = count(State.WAITING);
            long suspended = count(State.SUSPENDED);
            long nearlyFull = nearlyFullStacks();
            if (waiting > 0) {
                out.append(' ').append(waiting).append(" waiting (blocked).");
            }
            if (suspended > 0) {
                out.append(' ').append(suspended).append(" suspended.");
            }
            if (nearlyFull > 0) {
                out.append(' ').append(nearlyFull)
                        .append(nearlyFull == 1
                                ? " stack nearly full."
                                : " stacks nearly full.");
            }
            return out.toString();
        }
    }

    /**
     * Parse one snapshot. If the text contains several snapshots (for
     * example a whole serial log), only the latest complete one is used,
     * because mixing two moments would show threads that never coexisted.
     *
     * @throws IllegalArgumentException with a plain reason when the input
     *         is empty, oversized, or contains a malformed thread record
     */
    public static Report parse(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException(
                    "No snapshot text. Run 'kernel thread list' (older Zephyr: "
                            + "'kernel threads') on the target, then paste or "
                            + "open the output.");
        }
        if (input.length() > MAX_INPUT_CHARS) {
            throw new IllegalArgumentException(
                    "Snapshot is too large (" + input.length()
                            + " characters; limit " + MAX_INPUT_CHARS
                            + "). Paste only the thread list output.");
        }
        if (input.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(
                    "Snapshot contains NUL bytes, so it is not plain Zephyr "
                            + "text output.");
        }
        String cleaned = ANSI_ESCAPE.matcher(input).replaceAll("");
        String[] lines = cleaned.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].length() > MAX_LINE_CHARS) {
                throw new IllegalArgumentException(
                        "Line " + (i + 1) + " is too long ("
                                + lines[i].length() + " characters; limit "
                                + MAX_LINE_CHARS + ").");
            }
        }

        List<ThreadInfo> shell = null;
        List<ThreadInfo> analyzer = null;
        List<String> shellWarnings = List.of();
        List<String> analyzerWarnings = List.of();
        int shellEnd = -1;
        int analyzerEnd = -1;

        int i = 0;
        while (i < lines.length) {
            if (ANALYZER_HEADER.matcher(lines[i]).matches()
                    || ANALYZER_RECORD.matcher(lines[i]).matches()) {
                Parsed parsed = parseAnalyzer(lines, i);
                analyzer = parsed.threads();
                analyzerWarnings = parsed.warnings();
                analyzerEnd = parsed.endIndex();
                i = Math.max(parsed.endIndex(), i + 1);
            } else if (SHELL_HEADER.matcher(lines[i]).matches()
                    || SHELL_THREADS_HEADER.matcher(lines[i]).matches()
                    || isShellRecordStart(lines, i)) {
                Parsed parsed = parseShell(lines, i);
                if (!parsed.threads().isEmpty()) {
                    shell = parsed.threads();
                    shellWarnings = parsed.warnings();
                    shellEnd = parsed.endIndex();
                }
                i = Math.max(parsed.endIndex(), i + 1);
            } else {
                i++;
            }
        }

        // Whichever complete snapshot appears last in the text wins.
        if (shell != null && shellEnd >= analyzerEnd) {
            return new Report(Source.KERNEL_THREAD_LIST, shell, shellWarnings);
        }
        if (analyzer != null) {
            return new Report(Source.THREAD_ANALYZER, analyzer,
                    analyzerWarnings);
        }
        throw new IllegalArgumentException(
                "No Zephyr thread records found. Expected 'kernel thread "
                        + "list' / 'kernel threads' output or Thread "
                        + "Analyzer output.");
    }

    private record Parsed(List<ThreadInfo> threads, List<String> warnings,
                          int endIndex) { }

    private static boolean isShellRecordStart(String[] lines, int index) {
        if (!SHELL_RECORD.matcher(lines[index]).matches()) {
            return false;
        }
        int next = nextNonBlank(lines, index + 1);
        return next < lines.length
                && SHELL_OPTIONS.matcher(lines[next]).matches();
    }

    private static int nextNonBlank(String[] lines, int index) {
        int i = index;
        while (i < lines.length && lines[i].isBlank()) {
            i++;
        }
        return i;
    }

    private static Parsed parseShell(String[] lines, int start) {
        List<ThreadInfo> threads = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int i = start;
        // Skip the Scheduler:/Threads: banner lines of this snapshot.
        while (i < lines.length
                && (SHELL_HEADER.matcher(lines[i]).matches()
                        || SHELL_THREADS_HEADER.matcher(lines[i]).matches()
                        || lines[i].isBlank())) {
            i++;
        }
        while (i < lines.length) {
            if (lines[i].isBlank()) {
                i++;
                continue;
            }
            Matcher record = SHELL_RECORD.matcher(lines[i]);
            if (!record.matches()) {
                break;
            }
            int recordLine = i + 1;
            boolean current = record.group(1) != null;
            String address = record.group(2).toLowerCase(Locale.ROOT);
            String name = record.group(3) == null
                    ? "(unnamed)" : record.group(3).trim();
            checkName(name, recordLine);

            int optionsIndex = nextNonBlank(lines, i + 1);
            if (optionsIndex >= lines.length) {
                throw malformed(recordLine, name,
                        "record ends before its options/priority line");
            }
            Matcher options = SHELL_OPTIONS.matcher(lines[optionsIndex]);
            if (!options.matches()) {
                // An address line with no options line after it is some
                // other log text, not a thread record. Stop this snapshot
                // here rather than guessing.
                break;
            }
            long optionBits = parseHex(options.group(1), recordLine, name);
            int priority = parsePriority(options.group(2), recordLine, name);
            long timeout = parseLong(options.group(3), recordLine, name,
                    "timeout");

            int stateIndex = nextNonBlank(lines, optionsIndex + 1);
            if (stateIndex >= lines.length) {
                throw malformed(recordLine, name,
                        "record ends before its state line");
            }
            Matcher state = SHELL_STATE.matcher(lines[stateIndex]);
            if (!state.matches()) {
                throw malformed(recordLine, name,
                        "expected a 'state:' line after the options line");
            }
            String rawState = state.group(1).trim();
            String entry = state.group(2) == null ? null
                    : state.group(2).toLowerCase(Locale.ROOT);

            int cursor = nextNonBlank(lines, stateIndex + 1);
            Long cpuCycles = null;
            Integer cpuPercent = null;
            if (cursor < lines.length) {
                Matcher cycles = SHELL_CYCLES.matcher(lines[cursor]);
                if (cycles.matches()) {
                    cpuCycles = parseLong(cycles.group(1), recordLine, name,
                            "execution cycles");
                    cpuPercent = cycles.group(2) == null ? null
                            : parsePercent(cycles.group(2), recordLine, name);
                    cursor = nextNonBlank(lines, cursor + 1);
                }
            }

            Long stackSize = null;
            Long stackUnused = null;
            Long stackUsed = null;
            Integer stackPercent = null;
            if (cursor < lines.length) {
                Matcher stack = SHELL_STACK.matcher(lines[cursor]);
                if (stack.matches()) {
                    stackSize = parseLong(stack.group(1), recordLine, name,
                            "stack size");
                    stackUnused = parseLong(stack.group(2), recordLine, name,
                            "stack unused");
                    stackUsed = parseLong(stack.group(3), recordLine, name,
                            "stack usage");
                    long usageTotal = parseLong(stack.group(4), recordLine,
                            name, "stack usage total");
                    stackPercent = parsePercent(stack.group(5), recordLine,
                            name);
                    checkStack(name, recordLine, stackSize, stackUnused,
                            stackUsed, usageTotal, stackPercent, warnings);
                    cursor = nextNonBlank(lines, cursor + 1);
                } else if (lines[cursor].stripLeading()
                        .toLowerCase(Locale.ROOT).startsWith("stack")) {
                    throw malformed(recordLine, name,
                            "stack line is not in the expected Zephyr format");
                }
            }

            threads.add(new ThreadInfo(name, address, current, priority,
                    rawState, stateOf(rawState, current), entry, timeout,
                    optionBits, stackSize, stackUnused, stackUsed,
                    stackPercent, cpuCycles, cpuPercent));
            if (threads.size() > MAX_THREADS) {
                throw new IllegalArgumentException(
                        "Snapshot has more than " + MAX_THREADS
                                + " threads; refusing to show a partial list.");
            }
            i = cursor;
        }
        checkDuplicates(threads, warnings);
        return new Parsed(threads, warnings, i);
    }

    private static Parsed parseAnalyzer(String[] lines, int start) {
        List<ThreadInfo> threads = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int i = start;
        if (ANALYZER_HEADER.matcher(lines[i]).matches()) {
            i++;
        }
        while (i < lines.length) {
            if (lines[i].isBlank()) {
                i++;
                continue;
            }
            Matcher record = ANALYZER_RECORD.matcher(lines[i]);
            if (!record.matches()) {
                break;
            }
            int recordLine = i + 1;
            String name = record.group(1).trim();
            checkName(name, recordLine);
            long stackUnused = parseLong(record.group(2), recordLine, name,
                    "stack unused");
            long stackUsed = parseLong(record.group(3), recordLine, name,
                    "stack usage");
            long stackSize = parseLong(record.group(4), recordLine, name,
                    "stack size");
            int stackPercent = parsePercent(record.group(5), recordLine,
                    name);
            Integer cpuPercent = record.group(6) == null ? null
                    : parsePercent(record.group(6), recordLine, name);
            checkStack(name, recordLine, stackSize, stackUnused, stackUsed,
                    stackSize, stackPercent, warnings);

            Long cpuCycles = null;
            Integer priority = null;
            int cursor = nextNonBlank(lines, i + 1);
            while (cursor < lines.length) {
                Matcher cycles = ANALYZER_CYCLES.matcher(lines[cursor]);
                Matcher prio = ANALYZER_PRIORITY.matcher(lines[cursor]);
                if (cycles.matches()) {
                    cpuCycles = parseLong(cycles.group(1), recordLine, name,
                            "CPU cycles");
                } else if (prio.matches()) {
                    priority = parsePriority(prio.group(1), recordLine, name);
                } else {
                    break;
                }
                cursor = nextNonBlank(lines, cursor + 1);
            }

            // Thread Analyzer prints no state, address or entry point, so
            // those stay unknown instead of being guessed.
            threads.add(new ThreadInfo(name, null, false, priority, "",
                    State.UNKNOWN, null, null, null, stackSize, stackUnused,
                    stackUsed, stackPercent, cpuCycles, cpuPercent));
            if (threads.size() > MAX_THREADS) {
                throw new IllegalArgumentException(
                        "Snapshot has more than " + MAX_THREADS
                                + " threads; refusing to show a partial list.");
            }
            i = cursor;
        }
        if (threads.isEmpty()) {
            throw new IllegalArgumentException(
                    "Thread Analyzer header found, but no thread records "
                            + "followed it.");
        }
        checkDuplicates(threads, warnings);
        return new Parsed(threads, warnings, i);
    }

    /**
     * Map Zephyr's own state words to a plain state. Zephyr state is a set
     * of bits, so words can combine; the most blocking word wins. A blank
     * state (seen for the idle thread) stays unknown unless the capture
     * marked the thread current with '*'.
     */
    static State stateOf(String rawState, boolean current) {
        String words = rawState.toLowerCase(Locale.ROOT);
        if (words.contains("dead")) {
            return State.DEAD;
        }
        if (words.contains("suspend")) {
            return State.SUSPENDED;
        }
        if (words.contains("pending") || words.contains("blocked")) {
            return State.WAITING;
        }
        if (words.contains("sleeping")) {
            return State.SLEEPING;
        }
        if (words.contains("queued") || words.contains("ready")) {
            return current ? State.CURRENT : State.READY;
        }
        if (words.contains("running") || current) {
            return State.CURRENT;
        }
        return State.UNKNOWN;
    }

    private static void checkStack(String name, int line, long size,
                                   long unused, long used, long usageTotal,
                                   int percent, List<String> warnings) {
        if (size <= 0 || size > (1L << 30)) {
            throw malformed(line, name,
                    "stack size " + size + " is not believable");
        }
        if (unused < 0 || used < 0 || unused > size || used > size) {
            throw malformed(line, name,
                    "stack unused/usage does not fit the stack size");
        }
        if (usageTotal != size) {
            warnings.add(name + ": stack size " + size
                    + " differs from the usage total " + usageTotal
                    + " in the capture; both are shown as printed.");
        }
        long sum = unused + used;
        if (Math.abs(sum - size) > Math.max(64, size / 20)) {
            warnings.add(name + ": unused (" + unused + ") + used (" + used
                    + ") does not add up to the stack size (" + size
                    + "); figures are shown as printed.");
        }
        long expectedPercent = Math.round(used * 100.0 / size);
        if (Math.abs(expectedPercent - percent) > 2) {
            warnings.add(name + ": printed stack use " + percent
                    + "% does not match " + used + " / " + size
                    + " bytes; the printed percentage is shown.");
        }
    }

    private static void checkDuplicates(List<ThreadInfo> threads,
                                        List<String> warnings) {
        for (int a = 0; a < threads.size(); a++) {
            for (int b = a + 1; b < threads.size(); b++) {
                String first = threads.get(a).address();
                String second = threads.get(b).address();
                if (first != null && first.equals(second)) {
                    warnings.add("Two records share thread address "
                            + first + " (" + threads.get(a).name() + ", "
                            + threads.get(b).name()
                            + "); the capture may mix two moments.");
                    return;
                }
            }
        }
    }

    private static void checkName(String name, int line) {
        if (name.isEmpty()) {
            throw malformed(line, name, "thread name is empty");
        }
        if (name.length() > MAX_NAME_CHARS) {
            throw malformed(line, name.substring(0, 32) + "...",
                    "thread name is longer than " + MAX_NAME_CHARS
                            + " characters");
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                throw malformed(line, name,
                        "thread name contains control characters");
            }
        }
    }

    private static int parsePriority(String text, int line, String name) {
        long value = parseLong(text, line, name, "priority");
        if (value < -1024 || value > 1024) {
            throw malformed(line, name,
                    "priority " + value + " is not believable");
        }
        return (int) value;
    }

    private static int parsePercent(String text, int line, String name) {
        long value = parseLong(text, line, name, "percentage");
        if (value < 0 || value > 100) {
            throw malformed(line, name,
                    "percentage " + value + " is outside 0-100");
        }
        return (int) value;
    }

    private static long parseLong(String text, int line, String name,
                                  String field) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw malformed(line, name,
                    field + " value '" + text + "' is not a number");
        }
    }

    private static long parseHex(String text, int line, String name) {
        try {
            return Long.parseUnsignedLong(text.substring(2), 16);
        } catch (NumberFormatException e) {
            throw malformed(line, name,
                    "options value '" + text + "' is not hexadecimal");
        }
    }

    private static IllegalArgumentException malformed(int line, String name,
                                                      String reason) {
        return new IllegalArgumentException(
                "Malformed thread record at line " + line
                        + (name == null || name.isEmpty()
                                ? "" : " (" + name + ")")
                        + ": " + reason + ".");
    }
}
