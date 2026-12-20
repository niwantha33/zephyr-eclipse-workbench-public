// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Bounded, same-file ISR call-path candidates. Not a compiler call graph. */
final class Rel06IsrBlockingRule implements CodeRule {
    private static final int MAX_CHARS = 256 * 1024;
    private static final int MAX_FUNCTIONS = 512;
    private static final int MAX_ARGS = 16;
    private static final int MAX_FINDINGS = 512;
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*|->|::|\\S");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*");
    private static final Set<String> THREAD_ONLY = Set.of(
            "k_mutex_lock", "k_mutex_unlock", "k_sleep", "k_msleep", "k_usleep", "k_yield");
    // Value is the exact number of API arguments; timeout is the final argument.
    private static final Map<String, Integer> TIMED = Map.ofEntries(
            Map.entry("k_sem_take", 2), Map.entry("k_msgq_get", 3),
            Map.entry("k_msgq_put", 3), Map.entry("k_fifo_get", 2),
            Map.entry("k_lifo_get", 2), Map.entry("k_mem_slab_alloc", 3),
            Map.entry("k_heap_alloc", 3), Map.entry("k_heap_aligned_alloc", 4));
    private static final Map<String, Integer> REGISTRATION = Map.of(
            "IRQ_CONNECT", 5, "IRQ_DIRECT_CONNECT", 4,
            "irq_connect_dynamic", 5, "k_irq_connect_dynamic", 5);
    private record Token(String text, int line) {}
    private record Body(int start, int end) {}
    private record Range(int start, int end) {}

    @Override public String id() { return "REL-06"; }
    @Override public String pack() { return "RELIABILITY"; }
    @Override public String name() { return "No blocking in interrupt context"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.ADVISORY; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        int length = 0;
        for (String line : lines) {
            if (line.length() >= MAX_CHARS - length || line.stripTrailing().endsWith("\\")
                    || line.contains("R\"") || line.contains("??") || line.contains("<%")
                    || line.contains("%>") || line.contains("<:") || line.contains(":>")) return List.of();
            length += line.length() + 1;
        }
        var tokens = new ArrayList<Token>();
        var cleaned = CodeLineCleaning.clean(lines, false);
        for (int i = 0; i < cleaned.size(); i++) {
            String line = cleaned.get(i);
            if (line.stripLeading().startsWith("#")) continue;
            var matcher = TOKEN.matcher(line);
            while (matcher.find()) tokens.add(new Token(matcher.group(), i + 1));
        }
        int[] pair = delimiters(tokens);
        if (pair == null) return List.of();
        var bodies = new LinkedHashMap<String, Body>();
        var roots = new LinkedHashSet<String>();
        // Recognize simple top-level function definitions, never infer ISR from a name.
        for (int i = 0; i < tokens.size(); i++) {
            if (!at(tokens, i, "{")) continue;
            int close = pair[i];
            if (i > 0 && at(tokens, i - 1, ")")) {
                int open = pair[i - 1];
                String name = word(tokens, open - 1);
                boolean direct = "ISR_DIRECT_DECLARE".equals(name);
                if (direct) name = identifier(tokens, new Range(open + 1, i - 1));
                if (name != null) {
                    if (bodies.size() >= MAX_FUNCTIONS
                            || bodies.putIfAbsent(name, new Body(i + 1, close)) != null) return List.of();
                    if (direct) roots.add(name);
                }
            }
            i = close;
        }
        for (Body body : bodies.values()) {
            for (int i = body.start(); i < body.end(); i++) {
                String name = word(tokens, i);
                // A same-file definition is not established as the Zephyr registration API.
                if (name == null || !REGISTRATION.containsKey(name) || bodies.containsKey(name)
                        || !call(tokens, i)) continue;
                List<Range> args = arguments(tokens, pair, i + 1);
                if (args.size() == REGISTRATION.get(name)) {
                    String handler = identifier(tokens, args.get(2));
                    if (handler != null) roots.add(handler);
                }
            }
        }
        var pending = new ArrayDeque<>(roots);
        var visited = new LinkedHashSet<String>();
        var findings = new ArrayList<CodeFinding>();
        while (!pending.isEmpty()) {
            String name = pending.removeFirst();
            if (!visited.add(name)) continue;
            Body body = bodies.get(name);
            if (body == null) continue;
            for (int i = body.start(); i < body.end(); i++) {
                if (!call(tokens, i)) continue;
                String api = word(tokens, i);
                if (api == null) continue;
                if (bodies.containsKey(api)) {
                    if (!visited.contains(api)) pending.addLast(api);
                    continue;
                }
                String concern = null;
                if (THREAD_ONLY.contains(api)) {
                    concern = "thread-only API";
                } else if (TIMED.containsKey(api)) {
                    List<Range> args = arguments(tokens, pair, i + 1);
                    if (args.size() != TIMED.get(api)) continue;
                    Range timeout = args.get(args.size() - 1);
                    while (at(tokens, timeout.start(), "(") && pair[timeout.start()] == timeout.end() - 1) {
                        timeout = new Range(timeout.start() + 1, timeout.end() - 1);
                    }
                    String value = identifier(tokens, timeout);
                    if ("K_NO_WAIT".equals(value)) continue;
                    concern = "K_FOREVER".equals(value) ? "unbounded timeout"
                            : "timeout not established as K_NO_WAIT";
                }
                if (concern != null) {
                    findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, tokens.get(i).line(),
                            "Possible ISR call path to " + name + ": " + api + " (" + concern + ").",
                            "Verify ISR reachability and timeout semantics; defer thread-only or waiting work to a thread/workqueue."));
                    if (findings.size() >= MAX_FINDINGS) return findings;
                }
            }
        }
        return findings;
    }

    private static boolean at(List<Token> tokens, int i, String value) {
        return i >= 0 && i < tokens.size() && tokens.get(i).text().equals(value);
    }

    private static String word(List<Token> tokens, int i) {
        if (i < 0 || i >= tokens.size()) return null;
        String value = tokens.get(i).text();
        return IDENTIFIER.matcher(value).matches() ? value : null;
    }

    private static String identifier(List<Token> tokens, Range range) {
        return range.end() == range.start() + 1 ? word(tokens, range.start()) : null;
    }

    private static boolean call(List<Token> tokens, int i) {
        return at(tokens, i + 1, "(") && !at(tokens, i - 1, ".")
                && !at(tokens, i - 1, "->") && !at(tokens, i - 1, "::");
    }

    /** Pair all delimiters in one pass. Malformed input is outside the recognizer. */
    private static int[] delimiters(List<Token> tokens) {
        int[] pair = new int[tokens.size()];
        Arrays.fill(pair, -1);
        var stack = new ArrayDeque<Integer>();
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i).text();
            switch (token) {
                case "(", "[", "{" -> stack.push(i);
                case ")", "]", "}" -> {
                    if (stack.isEmpty()) return null;
                    int open = stack.pop();
                    String expected = token.equals(")") ? "(" : token.equals("]") ? "[" : "{";
                    if (!at(tokens, open, expected)) return null;
                    pair[open] = i;
                    pair[i] = open;
                }
                default -> { }
            }
        }
        return stack.isEmpty() ? pair : null;
    }

    private static List<Range> arguments(List<Token> tokens, int[] pair, int open) {
        int close = pair[open];
        if (close <= open + 1) return List.of();
        var args = new ArrayList<Range>();
        int start = open + 1;
        for (int i = start; i < close; i++) {
            if (at(tokens, i, "(") || at(tokens, i, "[") || at(tokens, i, "{")) {
                i = pair[i];
            } else if (at(tokens, i, ",")) {
                if (i == start || args.size() >= MAX_ARGS - 1) return List.of();
                args.add(new Range(start, i));
                start = i + 1;
            }
        }
        if (start == close) return List.of();
        args.add(new Range(start, close));
        return args;
    }
}
