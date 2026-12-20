// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Classifies supported compiler bounds diagnostics, not source-level safety proofs. */
public final class BufferBoundsDiagnostic {
    public static final String RULE_ID = "REL-04";
    private static final int MAX_MESSAGE_CHARS = 8192;
    private static final Pattern OPTION = Pattern.compile(
            " \\[-W(?:error=)?(array-bounds(?:-pointer-arithmetic)?|stringop-overflow|stringop-overread|stringop-truncation|sizeof-pointer-memaccess|sizeof-array-argument|fortify-source)(?:=[0-9]*)?\\]$");

    public enum Kind { BOUNDS, COPY_OVERFLOW, COPY_OVERREAD, TRUNCATION, SIZEOF_LENGTH, FORTIFIED_BOUNDS }

    private BufferBoundsDiagnostic() {}

    public static Optional<Kind> classify(String message) {
        if (message == null || message.length() > MAX_MESSAGE_CHARS
                || message.chars().anyMatch(c -> (Character.isISOControl(c) && c != '\t') || c == 0x2028 || c == 0x2029)) {
            return Optional.empty();
        }
        var match = OPTION.matcher(message.stripTrailing());
        if (!match.find() || message.substring(0, match.start()).isBlank()) return Optional.empty();
        String option = match.group(1);
        return switch (option) {
            case "array-bounds", "array-bounds-pointer-arithmetic" -> Optional.of(Kind.BOUNDS);
            case "stringop-overflow" -> Optional.of(Kind.COPY_OVERFLOW);
            case "stringop-overread" -> Optional.of(Kind.COPY_OVERREAD);
            case "stringop-truncation" -> Optional.of(Kind.TRUNCATION);
            case "sizeof-pointer-memaccess", "sizeof-array-argument" -> Optional.of(Kind.SIZEOF_LENGTH);
            case "fortify-source" -> {
                String diagnostic = message.substring(0, match.start()).toLowerCase(Locale.ROOT);
                // Fortify also diagnoses non-bounds issues. Only classify known bounds language.
                yield diagnostic.contains("overflow") || diagnostic.contains("out of bounds")
                        || diagnostic.contains("out-of-bounds") || diagnostic.contains("overread")
                        || diagnostic.contains("buffer size")
                        ? Optional.of(Kind.FORTIFIED_BOUNDS) : Optional.empty();
            }
            default -> Optional.empty();
        };
    }

    public static String explanation(Kind kind) {
        return switch (kind) {
            case BOUNDS -> "Compiler reports a possible invalid array or object access; verify the index and object extent.";
            case COPY_OVERFLOW -> "Compiler reports a potentially excessive write or copy bound; check destination capacity in bytes and length conversion.";
            case COPY_OVERREAD -> "Compiler reports a potentially excessive read; verify readable source extent as well as destination capacity.";
            case TRUNCATION -> "Compiler reports possible truncation; verify the intended length and string termination.";
            case SIZEOF_LENGTH -> "Compiler reports suspicious sizeof usage; distinguish pointer size, element count and actual buffer capacity.";
            case FORTIFIED_BOUNDS -> "Compiler reports a fortified memory or string bounds concern; verify source and destination extents.";
        };
    }

    public static boolean required(CodeRuleConfig config) {
        return config.severityOverrides().getOrDefault(RULE_ID, CodeSeverity.ADVISORY)
                == CodeSeverity.REQUIRED;
    }
}
