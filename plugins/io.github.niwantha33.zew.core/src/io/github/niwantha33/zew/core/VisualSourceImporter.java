// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Bounded lexical discovery, not a C compiler or a configured Zephyr build. */
public final class VisualSourceImporter {
    private VisualSourceImporter() { }
    public static final int MAX_FILES = 128, MAX_SOURCE_CHARS = 2_000_000, MAX_TOKENS = 300_000;
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*|[0-9][A-Za-z_0-9]*|[^\\s]");
    private static final Map<String, Kind> DEFINITIONS = Map.of(
            "K_THREAD_DEFINE", Kind.THREAD, "K_MSGQ_DEFINE", Kind.QUEUE, "K_MUTEX_DEFINE", Kind.MUTEX,
            "K_SEM_DEFINE", Kind.SEMAPHORE, "K_EVENT_DEFINE", Kind.EVENT, "K_TIMER_DEFINE", Kind.TIMER);
    private static final Map<String, Operation> OPERATIONS = Map.ofEntries(
            Map.entry("k_msgq_put", Operation.QUEUE_PUT), Map.entry("k_msgq_get", Operation.QUEUE_GET),
            Map.entry("k_mutex_lock", Operation.MUTEX_LOCK), Map.entry("k_mutex_unlock", Operation.MUTEX_UNLOCK),
            Map.entry("k_sem_take", Operation.SEM_TAKE), Map.entry("k_sem_give", Operation.SEM_GIVE),
            Map.entry("k_event_post", Operation.EVENT_POST), Map.entry("k_event_clear", Operation.EVENT_CLEAR),
            Map.entry("k_event_wait", Operation.EVENT_WAIT_ANY), Map.entry("k_event_wait_all", Operation.EVENT_WAIT_ALL),
            Map.entry("k_timer_start", Operation.TIMER_START), Map.entry("k_timer_stop", Operation.TIMER_STOP),
            Map.entry("k_timer_status_sync", Operation.TIMER_STATUS_SYNC));
    public record Source(String path, String text) { }
    public record Result(VisualSystemModel model, List<String> observations, List<String> limitations) {
        public Result { observations = List.copyOf(observations); limitations = List.copyOf(limitations); }
    }
    private record Token(String text, int line) { }
    private record Call(List<String> args, int end) { }
    private record Unit(Source source, List<Token> tokens, String digest) { }
    private record Definition(Unit unit, Token token, Kind kind, List<String> args) { }
    private record Function(Unit unit, String name, int start, int end) { }

    public static Result discover(List<Source> sources) {
        if (sources.size() > MAX_FILES) throw new IllegalArgumentException("Too many source files; select a smaller input set.");
        long chars = 0;
        Set<String> paths = new HashSet<>();
        for (Source s : sources) {
            if (s.path() == null || s.path().isBlank() || s.path().length() > 256
                    || s.path().codePoints().anyMatch(Character::isISOControl) || !paths.add(s.path()) || s.text() == null)
                throw new IllegalArgumentException("Invalid or duplicate source path.");
            chars += s.text().length();
            if (chars > MAX_SOURCE_CHARS) throw new IllegalArgumentException("Source character budget exceeded.");
        }
        List<String> notes = new ArrayList<>();
        List<Definition> definitions = new ArrayList<>();
        List<Unit> units = new ArrayList<>();
        int tokenCount = 0;
        for (Source s : sources.stream().sorted(Comparator.comparing(Source::path)).toList()) {
            Unit u = new Unit(s, tokenize(s.text()), digest(s.text()));
            tokenCount += u.tokens().size();
            if (tokenCount > MAX_TOKENS) throw new IllegalArgumentException("Source token budget exceeded.");
            units.add(u);
            List<Token> ts = u.tokens();
            int depth = 0;
            for (int i = 0; i < ts.size(); i++) {
                String v = ts.get(i).text();
                if (v.equals("{")) depth++;
                if (v.equals("}")) depth = Math.max(0, depth - 1);
                if (v.equals("k_thread_create") || v.matches("k_(msgq|mutex|sem|event|timer)_init"))
                    note(notes, u, ts.get(i), "Dynamic initialization not reconstructed: " + v);
                if (depth != 0 || !DEFINITIONS.containsKey(v)) continue;
                Call call = call(ts, i + 1);
                if (call == null || call.args().isEmpty() || !IDENT.matcher(call.args().get(0)).matches()) {
                    note(notes, u, ts.get(i), "Unresolved definition " + v); continue;
                }
                definitions.add(new Definition(u, ts.get(i), DEFINITIONS.get(v), call.args()));
                i = call.end();
            }
        }
        Map<String, Integer> counts = new HashMap<>();
        for (Definition d : definitions) counts.merge(d.args().get(0), 1, Integer::sum);
        VisualSystemModel model = new VisualSystemModel();
        Map<String, Node> symbols = new LinkedHashMap<>();
        Map<String, Definition> threadDefs = new LinkedHashMap<>();
        for (Definition d : definitions) {
            String name = d.args().get(0);
            if (counts.get(name) != 1 || name.length() > 80) {
                note(notes, d.unit(), d.token(), "Ambiguous or overlong symbol skipped: " + name); continue;
            }
            if (model.nodes().size() >= VisualSystemModel.MAX_NODES)
                throw new IllegalArgumentException("Discovered node limit exceeded.");
            int index = model.nodes().size();
            Node n = model.add(d.kind(), name, 30 + index % 5 * 200, 30 + index / 5 * 90);
            symbols.put(name, n);
            String observation = d.token().text();
            if (d.kind() == Kind.THREAD) {
                threadDefs.put(name, d);
                if (d.args().size() == 9) {
                    observation += " stack=" + d.args().get(1) + " entry=" + d.args().get(2)
                            + " priority=" + d.args().get(6);
                }
                note(notes, d.unit(), d.token(), name + ": thread timing/activation unverified; configure manually. " + observation);
            } else {
                try {
                    ResourceSettings settings = switch (d.kind()) {
                        case QUEUE -> { requireArgs(d, 4); yield new QueueSettings(intValue(d.args().get(1)), intValue(d.args().get(2)), intValue(d.args().get(3))); }
                        case MUTEX -> { requireArgs(d, 1); yield new MutexSettings(); }
                        case SEMAPHORE -> { requireArgs(d, 3); yield new SemaphoreSettings(number(d.args().get(1)), number(d.args().get(2))); }
                        case EVENT -> { requireArgs(d, 1); yield new EventSettings(0); }
                        case TIMER -> null; // Definition supplies callbacks, not start delay/period.
                        default -> throw new IllegalArgumentException("Unsupported declaration.");
                    };
                    if (settings != null) model.configureResource(n.id(), settings);
                    else note(notes, d.unit(), d.token(), name + ": timer delay/period not inferred.");
                } catch (IllegalArgumentException ex) {
                    note(notes, d.unit(), d.token(), name + ": unresolved resource parameters; " + ex.getMessage());
                }
            }
            model.recordSourceEvidence(n.id(), new SourceEvidence(d.unit().source().path(), d.token().line(),
                    d.unit().digest(), observation.substring(0, Math.min(256, observation.length()))));
        }
        Map<String, List<Function>> bodies = new HashMap<>();
        for (Unit u : units) for (Function f : functions(u))
            bodies.computeIfAbsent(u.source().path() + "\n" + f.name(), k -> new ArrayList<>()).add(f);
        for (var item : threadDefs.entrySet()) {
            Definition d = item.getValue();
            if (d.args().size() != 9 || !IDENT.matcher(d.args().get(2)).matches()) continue;
            List<Function> candidates = bodies.getOrDefault(d.unit().source().path() + "\n" + d.args().get(2), List.of());
            if (candidates.size() != 1) {
                note(notes, d.unit(), d.token(), item.getKey() + ": entry body not uniquely resolved in the same file.");
                continue;
            }
            Function f = candidates.get(0);
            List<Token> ts = f.unit().tokens();
            for (int i = f.start(); i < f.end(); i++) {
                Operation op = OPERATIONS.get(ts.get(i).text());
                if (op == null) continue;
                Call call = call(ts, i + 1);
                if (call == null || call.end() >= f.end() || call.args().isEmpty()) continue;
                String target = call.args().get(0);
                if (target.startsWith("&")) target = target.substring(1);
                else target = "";
                Node resource = symbols.get(target);
                if (resource == null || !op.supports(Kind.THREAD, resource.kind())) {
                    note(notes, f.unit(), ts.get(i), "Unresolved direct resource operation: " + op); continue;
                }
                try {
                    long mask = op.needsMask() && call.args().size() > 1 ? number(call.args().get(1)) : 0;
                    Link link = new Link(symbols.get(item.getKey()).id(), resource.id(), op, mask);
                    if (!model.links().contains(link)) model.connect(link);
                    note(notes, f.unit(), ts.get(i), item.getKey() + " -> " + target + " " + op + " (lexical candidate)");
                } catch (IllegalArgumentException ex) {
                    note(notes, f.unit(), ts.get(i), "Unresolved operation " + op + ": " + ex.getMessage());
                }
            }
        }
        return new Result(model, notes, List.of(
                "Lexical candidates only; conditional compilation, macro expansion, symbol shadowing and actual build membership are not resolved.",
                "Only explicit static K_*_DEFINE macros and direct &symbol calls in same-file thread entry bodies are recognized.",
                "Dynamic objects, wrapper/helper calls, aliases, callbacks, cross-file entry resolution and computed values are not reconstructed.",
                "Timing, activation, scheduling and behavior are not inferred. Verify every imported node and connection against the selected build.",
                "Source hashes cover decoded UTF-8 text re-encoded as UTF-8; observations are historical, not continuously synchronized."));
    }

    private static void note(List<String> notes, Unit u, Token t, String message) {
        if (notes.size() < 2000) notes.add(u.source().path() + ":" + t.line() + ": "
                + message.substring(0, Math.min(512, message.length())));
        else if (notes.size() == 2000) notes.add("Additional observations omitted (report limit).");
    }
    private static void requireArgs(Definition d, int count) {
        if (d.args().size() != count) throw new IllegalArgumentException("Unexpected macro arguments.");
    }
    private static int intValue(String text) {
        long value = number(text);
        if (value > Integer.MAX_VALUE) throw new IllegalArgumentException("Value exceeds signed integer range.");
        return (int)value;
    }
    private static long number(String text) {
        if (!text.matches("(?:0[xX][0-9a-fA-F]+|0[0-7]*|[1-9][0-9]*)(?:[uU](?:[lL]{1,2})?|[lL]{1,2}[uU]?)?"))
            throw new IllegalArgumentException("Not a supported nonnegative integer literal.");
        String v = text.replaceFirst("[uUlL]+$", "");
        try {
            return v.startsWith("0x") || v.startsWith("0X") ? Long.parseLong(v.substring(2), 16)
                    : v.length() > 1 && v.startsWith("0") ? Long.parseLong(v, 8) : Long.parseLong(v);
        } catch (NumberFormatException ex) { throw new IllegalArgumentException("Literal out of range.", ex); }
    }
    private static String digest(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    private static Call call(List<Token> ts, int open) {
        if (open >= ts.size() || !ts.get(open).text().equals("(")) return null;
        int depth = 1;
        List<String> args = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        for (int i = open + 1; i < ts.size() && i - open <= 4096; i++) {
            String t = ts.get(i).text();
            if (t.equals("(")) depth++;
            // Parenthesis-aware arguments; braces/brackets are not supported expressions.
            if (t.equals(")")) {
                depth--;
                if (depth == 0) { if (!value.isEmpty() || !args.isEmpty()) args.add(value.toString()); return new Call(args, i); }
            }
            if (depth == 1 && t.equals(",")) { args.add(value.toString()); value.setLength(0); }
            else {
                if (!value.isEmpty() && Character.isLetterOrDigit(value.charAt(value.length() - 1))
                        && (Character.isLetterOrDigit(t.charAt(0)) || t.charAt(0) == '_')) value.append(' ');
                value.append(t);
            }
        }
        return null;
    }
    private static List<Function> functions(Unit u) {
        List<Function> found = new ArrayList<>();
        List<Token> ts = u.tokens();
        int depth = 0, start = -1;
        String name = null;
        for (int i = 0; i < ts.size(); i++) {
            String t = ts.get(i).text();
            if (t.equals("{")) {
                if (depth == 0) {
                    name = null;
                    if (i > 1 && ts.get(i - 1).text().equals(")")) {
                        int j = i - 2, p = 1;
                        for (; j >= 0; j--) {
                            if (ts.get(j).text().equals(")")) p++;
                            if (ts.get(j).text().equals("(") && --p == 0) break;
                        }
                        if (j > 0 && IDENT.matcher(ts.get(j - 1).text()).matches()) {
                            name = ts.get(j - 1).text(); start = i + 1;
                        }
                    }
                }
                depth++;
            } else if (t.equals("}") && depth > 0) {
                if (--depth == 0 && name != null) { found.add(new Function(u, name, start, i)); name = null; }
            }
        }
        return found;
    }
    private static List<Token> tokenize(String source) {
        // Preserve physical newlines while erasing comments, literals and directive lines.
        StringBuilder clean = new StringBuilder(source);
        boolean lineStart = true;
        for (int i = 0; i < source.length();) {
            char c = source.charAt(i);
            if (c == '\n') { lineStart = true; i++; continue; }
            if (Character.isWhitespace(c)) { i++; continue; }
            int end = i;
            if (lineStart && c == '#') {
                do {
                    end = source.indexOf('\n', end);
                    if (end < 0) { end = source.length(); break; }
                    int last = end - 1;
                    if (last >= i && source.charAt(last) == '\r') last--;
                    if (last < i || source.charAt(last) != '\\') break;
                    end++;
                } while (end < source.length());
            } else if (source.startsWith("//", i)) {
                end = source.indexOf('\n', i);
                if (end < 0) end = source.length();
            } else if (source.startsWith("/*", i)) {
                end = source.indexOf("*/", i + 2);
                end = end < 0 ? source.length() : end + 2;
            } else if (c == '"' || c == '\'') {
                end = i + 1;
                while (end < source.length()) {
                    char v = source.charAt(end++);
                    if (v == '\\' && end < source.length()) end++;
                    else if (v == c) break;
                }
                // Keep an opaque token, so a string cannot become an empty or numeric argument.
                clean.setCharAt(i, '@');
            }
            if (end > i) {
                boolean opaque = c == '"' || c == '\'';
                for (int j = i + (opaque ? 1 : 0); j < end; j++)
                    if (source.charAt(j) != '\n') clean.setCharAt(j, ' ');
                if (opaque) lineStart = false;
                else if (source.substring(i, end).indexOf('\n') >= 0) lineStart = true;
                i = end;
            } else { lineStart = false; i++; }
        }
        List<Token> tokens = new ArrayList<>();
        var matcher = TOKEN.matcher(clean);
        int cursor = 0, line = 1;
        while (matcher.find()) {
            while (cursor < matcher.start()) if (clean.charAt(cursor++) == '\n') line++;
            if (tokens.size() >= MAX_TOKENS) throw new IllegalArgumentException("Source token budget exceeded.");
            tokens.add(new Token(matcher.group(), line));
        }
        return tokens;
    }
}
