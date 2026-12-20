// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Read-only, bounded presentation adapter. Imported claims are never trusted approvals. */
public final class CodeAssuranceReviewModel {
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_ITEMS = 10000;
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern COMMIT = Pattern.compile("(?:[0-9a-f]{40}|[0-9a-f]{64})");
    private static final Pattern RULE = Pattern.compile("(?:REL-0[1-6]|HP-0[1-6]|R-0[1-5])");
    private static final Set<String> SOURCE_STATES = Set.of("lexical-observation", "partial-observation", "truncated", "unassessed");

    public record Source(String path, String sha256, String state) {}
    public record Finding(String rule, String severity, String path, int line, String sha256) {}
    public record Coverage(String rule, String severity, boolean enabled, String state) {}
    public record Change(String path, String kind, String state, String origin) {}
    public record Report(String sha256, String commit, String base, String policy, String profile,
                         String verdict, List<Finding> findings, List<Coverage> coverage,
                         List<Source> sources, List<String> removed, List<String> blockers,
                         List<String> deviations, String originState, List<Change> origins,
                         List<Change> rights, Map<String, Integer> rightsCounts, boolean rightsDetailsAvailable) {}
    public record Review(String sha256, String state, String purpose, String reviewer,
                         String evidenceSha256, long expiresAt, boolean matchesReport) {}

    private CodeAssuranceReviewModel() {}

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static Fields fields(byte[] bytes) {
        if (bytes == null || bytes.length > MAX_BYTES) throw invalid();
        try {
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return new Fields(MemoryProfilerJson.parseStrictFields(json));
        } catch (java.nio.charset.CharacterCodingException malformed) {
            throw invalid();
        }
    }

    public static Report parseReport(byte[] bytes) {
        Fields f = fields(bytes);
        f.require("schema", "1");
        f.require("merge_authorized", "false");
        f.require("flash_authorized", "false");
        String profile = f.oneOf("profile", Set.of("advisory", "strict"));
        String verdict = f.oneOf("verdict", Set.of("BLOCKED", "REVIEW_REQUIRED"));
        if (profile.equals("strict") != verdict.equals("BLOCKED")) throw invalid();
        String commit = f.pattern("commit", COMMIT);
        String base = f.nullablePattern("base_commit", COMMIT);
        String policy = f.pattern("policy_sha256", SHA);
        f.require("policy.profile", "\"" + profile + "\"");
        List<Source> sources = new ArrayList<>();
        Map<String, Source> byPath = new HashMap<>();
        for (String p : f.items("sources", MAX_ITEMS)) {
            String path = f.string(p + ".path", 4096);
            String hash = f.nullablePattern(p + ".sha256", SHA);
            String state = f.oneOf(p + ".state", SOURCE_STATES);
            if (!state.equals("unassessed") && hash == null) throw invalid();
            Source source = new Source(path, hash, state);
            if (byPath.putIfAbsent(path, source) != null) throw invalid();
            sources.add(source);
        }
        List<Coverage> coverage = new ArrayList<>();
        for (String prefix : List.of("REL-", "HP-", "R-")) {
            for (int i = 1; i <= (prefix.equals("R-") ? 5 : 6); i++) {
                String rule = prefix + "0" + i;
                coverage.add(new Coverage(rule,
                        f.oneOf("policy.rules." + rule + ".severity", Set.of("REQUIRED", "ADVISORY")),
                        f.bool("policy.rules." + rule + ".enabled"),
                        f.string("coverage." + rule, 128)));
            }
        }
        Map<String, Coverage> byRule = new HashMap<>();
        coverage.forEach(row -> byRule.put(row.rule(), row));
        List<Finding> findings = new ArrayList<>();
        for (String p : f.items("findings", MAX_ITEMS)) {
            String rule = f.pattern(p + ".rule", RULE);
            String severity = f.oneOf(p + ".severity", Set.of("REQUIRED", "ADVISORY"));
            String path = f.string(p + ".path", 4096);
            String hash = f.pattern(p + ".source_sha256", SHA);
            int line = f.integer(p + ".line", 1, 262144);
            Source source = byPath.get(path);
            Coverage rulePolicy = byRule.get(rule);
            if (source == null || !hash.equals(source.sha256()) || source.state().equals("unassessed")
                    || !rulePolicy.enabled() || !severity.equals(rulePolicy.severity())) throw invalid();
            findings.add(new Finding(rule, severity, path, line, hash));
        }
        f.require("provenance.rights_review_authenticated", "false");
        f.require("provenance.authorship_verified", "false");
        String originState = f.oneOf("provenance.origin_state", Set.of("base-required", "comparison-recorded"));
        if ((base == null) != originState.equals("base-required")) throw invalid();
        List<Change> origins = new ArrayList<>();
        for (String p : f.items("provenance.origin_changes", MAX_ITEMS)) {
            f.require(p + ".authorship_verified", "false");
            origins.add(new Change(f.string(p + ".path", 4096),
                    f.oneOf(p + ".change", Set.of("added", "modified", "removed")),
                    f.oneOf(p + ".state", Set.of("declaration-recorded", "declared-unknown",
                            "missing-declaration", "stale-declaration", "unsupported-change")),
                    f.oneOf(p + ".declared_origin", Set.of("human", "ai-assisted", "ai-generated", "unknown"))));
        }
        List<Change> rights = new ArrayList<>();
        boolean hasRights = f.hasArray("provenance.rights_changes");
        if (hasRights) for (String p : f.items("provenance.rights_changes", MAX_ITEMS)) {
            f.require(p + ".review_authenticated", "false");
            rights.add(new Change(f.string(p + ".path", 4096),
                    f.oneOf(p + ".change", Set.of("added", "modified", "removed")),
                    f.string(p + ".rights_evidence", 128), ""));
        }
        Map<String, Integer> counts = new HashMap<>();
        for (String key : f.values.keySet()) {
            if (key.startsWith("provenance.rights_counts.")) {
                counts.put(key.substring("provenance.rights_counts.".length()), f.integer(key, 0, 100000));
            }
        }
        return new Report(sha256(bytes), commit, base, policy, profile, verdict,
                List.copyOf(findings), List.copyOf(coverage), List.copyOf(sources),
                f.strings("removed_paths", MAX_ITEMS, 4096), f.strings("blockers", 128, 128),
                f.strings("deviations", 128, 128), originState, List.copyOf(origins),
                List.copyOf(rights), Map.copyOf(counts), hasRights);
    }

    public static Review parseReview(byte[] bytes, Report report) {
        if (report == null) throw invalid();
        Fields f = fields(bytes);
        f.require("schema", "1");
        f.require("rule", "\"R-05\"");
        f.require("signature_verified", "true");
        f.require("merge_authorized", "false");
        f.require("flash_authorized", "false");
        f.require("verdict", "\"BLOCKED\"");
        String state = f.oneOf("review_state", Set.of("signed-approval", "signed-rejection"));
        String purpose = f.oneOf("purpose", Set.of("merge-review", "flash-review"));
        String reviewer = f.pattern("reviewer", Pattern.compile("[a-z0-9][a-z0-9_.-]{0,63}"));
        String evidence = f.pattern("evidence_sha256", SHA);
        String commit = f.pattern("commit", COMMIT);
        String base = f.pattern("base_commit", COMMIT);
        String policy = f.pattern("policy_sha256", SHA);
        f.pattern("statement_sha256", SHA);
        f.pattern("context_sha256", SHA);
        f.pattern("trust_sha256", SHA);
        long expires = f.longInteger("expires_at", 1, Long.MAX_VALUE);
        boolean matches = report.profile().equals("strict") && evidence.equals(report.sha256())
                && commit.equals(report.commit()) && base.equals(report.base()) && policy.equals(report.policy());
        return new Review(sha256(bytes), state, purpose, reviewer, evidence, expires, matches);
    }

    /** Do not turn arbitrary imported paths into filesystem navigation targets. */
    public static boolean safeSourcePath(String path) {
        if (path == null || path.length() > 4096 || path.isBlank() || path.indexOf('\\') >= 0
                || path.indexOf(':') >= 0 || !path.toLowerCase(java.util.Locale.ROOT)
                    .matches(".*\\.(?:c|h|cc|hh|cpp|hpp|cxx|hxx|c\\+\\+|h\\+\\+|inl|ipp|tpp|inc)")) return false;
        for (String part : path.split("/", -1)) if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        return path.codePoints().noneMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT || Character.isSurrogate((char)c));
    }

    public static String display(String value) {
        if (value == null) return "Not available";
        var safe = new StringBuilder();
        value.codePoints().forEach(c -> {
            if (Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                    || (c >= 0xD800 && c <= 0xDFFF)) safe.append('?');
            else safe.appendCodePoint(c);
        });
        return safe.toString();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid, incomplete, oversized or unsupported assurance report");
    }

    private static final class Fields {
        final Map<String, String> values = new HashMap<>();
        Fields(List<MemoryProfilerJson.Row> rows) {
            for (var row : rows) if (values.putIfAbsent(row.field(), row.rawValue()) != null) throw invalid();
        }
        String raw(String key) {
            String value = values.get(key);
            if (value == null) throw invalid();
            return value;
        }
        void require(String key, String expected) {
            if (!raw(key).equals(expected)) throw invalid();
        }
        String string(String key, int max) {
            String value = MemoryProfilerJson.unquote(raw(key));
            if (value.isEmpty() || value.length() > max) throw invalid();
            return value;
        }
        String pattern(String key, Pattern pattern) {
            String value = string(key, 128);
            if (!pattern.matcher(value).matches()) throw invalid();
            return value;
        }
        String nullablePattern(String key, Pattern pattern) {
            return raw(key).equals("null") ? null : pattern(key, pattern);
        }
        String oneOf(String key, Set<String> allowed) {
            String value = string(key, 128);
            if (!allowed.contains(value)) throw invalid();
            return value;
        }
        boolean bool(String key) {
            return switch (raw(key)) {
                case "true" -> true;
                case "false" -> false;
                default -> throw invalid();
            };
        }
        int integer(String key, int min, int max) { return (int) longInteger(key, min, max); }
        long longInteger(String key, long min, long max) {
            String value = raw(key);
            if (!value.matches("[0-9]{1,19}")) throw invalid();
            long n = Long.parseLong(value);
            if (n < min || n > max) throw invalid();
            return n;
        }
        boolean hasArray(String key) {
            return values.containsKey(key) || values.keySet().stream().anyMatch(k -> k.startsWith(key + "["));
        }
        List<String> items(String key, int max) {
            if ("[]".equals(values.get(key))) return List.of();
            if (values.containsKey(key)) throw invalid();
            var indexes = new java.util.TreeSet<Integer>();
            String prefix = key + "[";
            for (String path : values.keySet()) {
                if (!path.startsWith(prefix)) continue;
                int close = path.indexOf(']', prefix.length());
                if (close < 0) throw invalid();
                String index = path.substring(prefix.length(), close);
                if (!index.matches("(?:0|[1-9][0-9]{0,5})")) throw invalid();
                int n = Integer.parseInt(index);
                if (n >= max) throw invalid();
                indexes.add(n);
            }
            if (indexes.isEmpty() || indexes.last() != indexes.size() - 1) throw invalid();
            return indexes.stream().map(i -> prefix + i + "]").toList();
        }
        List<String> strings(String key, int max, int maxChars) {
            return items(key, max).stream().map(p -> string(p, maxChars)).toList();
        }
    }
}
