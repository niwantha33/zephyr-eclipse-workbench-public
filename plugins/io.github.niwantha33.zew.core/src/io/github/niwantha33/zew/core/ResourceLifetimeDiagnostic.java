// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Classifies compiler-reported resource lifetime evidence, not proof of ownership. */
public final class ResourceLifetimeDiagnostic {
    public static final String RULE_ID = "REL-05";
    private static final int MAX_MESSAGE_CHARS = 8192;
    private static final Pattern OPTION = Pattern.compile(
            " \\[-W(?:error=)?(analyzer-(?:malloc-leak|file-leak|fd-leak|double-free|double-fclose|fd-double-close|use-after-free|fd-use-after-close|free-of-non-heap)|use-after-free(?:=[0-3]?)?|free-nonheap-object|thread-safety-analysis)\\]$");

    public enum Kind { LEAK, DOUBLE_RELEASE, USE_AFTER_RELEASE, INVALID_FREE, LOCK_PAIRING }

    private ResourceLifetimeDiagnostic() {}

    public static Optional<Kind> classify(String message) {
        if (message == null || message.length() > MAX_MESSAGE_CHARS
                || message.chars().anyMatch(c -> (Character.isISOControl(c) && c != '\t') || c == 0x2028 || c == 0x2029)) {
            return Optional.empty();
        }
        var match = OPTION.matcher(message.stripTrailing());
        if (!match.find() || message.substring(0, match.start()).isBlank()) return Optional.empty();
        String option = match.group(1);
        if (option.startsWith("use-after-free")) return Optional.of(Kind.USE_AFTER_RELEASE);
        return switch (option) {
            case "analyzer-malloc-leak", "analyzer-file-leak", "analyzer-fd-leak" -> Optional.of(Kind.LEAK);
            case "analyzer-double-free", "analyzer-double-fclose", "analyzer-fd-double-close" -> Optional.of(Kind.DOUBLE_RELEASE);
            case "analyzer-use-after-free", "analyzer-fd-use-after-close" -> Optional.of(Kind.USE_AFTER_RELEASE);
            case "analyzer-free-of-non-heap", "free-nonheap-object" -> Optional.of(Kind.INVALID_FREE);
            case "thread-safety-analysis" -> {
                // The same option also covers guarded data access; do not relabel those findings.
                String detail = message.substring(0, match.start()).toLowerCase(Locale.ROOT);
                yield detail.contains("not held on every path")
                        || detail.contains("still held at the end of function")
                        || (detail.contains("releasing ") && detail.contains("not held"))
                        || (detail.contains("acquiring ") && detail.contains("already held"))
                        ? Optional.of(Kind.LOCK_PAIRING) : Optional.empty();
            }
            default -> Optional.empty();
        };
    }

    public static String explanation(Kind kind) {
        return switch (kind) {
            case LEAK -> "Compiler reports a possible resource leak; review ownership and cleanup on every exit path.";
            case DOUBLE_RELEASE -> "Compiler reports possible repeated release; ensure each successful acquisition is released once.";
            case USE_AFTER_RELEASE -> "Compiler reports possible use after release; review aliases and lifetime.";
            case INVALID_FREE -> "Compiler reports release of a non-heap object; verify the matching allocator and ownership contract.";
            case LOCK_PAIRING -> "Compiler reports inconsistent lock state; check successful acquisition, matching release and every error path.";
        };
    }
}
