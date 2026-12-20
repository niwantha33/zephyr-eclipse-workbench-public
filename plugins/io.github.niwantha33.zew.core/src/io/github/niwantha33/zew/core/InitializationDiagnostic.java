// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.Optional;
import java.util.regex.Pattern;

/** Classifies compiler diagnostic options, not proven runtime defects. */
public final class InitializationDiagnostic {
    public static final String RULE_ID = "REL-03";
    private static final int MAX_MESSAGE_CHARS = 8192;
    private static final Pattern OPTION = Pattern.compile(
            " \\[-W(?:error=)?(uninitialized|maybe-uninitialized|sometimes-uninitialized|conditional-uninitialized)\\]$");
    public enum Kind { REPORTED_UNINITIALIZED, CONDITIONAL }

    private InitializationDiagnostic() {}

    public static Optional<Kind> classify(String message) {
        if (message == null || message.length() > MAX_MESSAGE_CHARS
                || message.chars().anyMatch(c -> (Character.isISOControl(c) && c != '\t') || c == 0x2028 || c == 0x2029)) {
            return Optional.empty();
        }
        var match = OPTION.matcher(message.stripTrailing());
        if (!match.find() || message.substring(0, match.start()).isBlank()) return Optional.empty();
        return Optional.of(match.group(1).equals("uninitialized")
                ? Kind.REPORTED_UNINITIALIZED : Kind.CONDITIONAL);
    }

    public static String explanation(Kind kind) {
        return switch (kind) {
            case REPORTED_UNINITIALIZED -> "Compiler reports uninitialized use; verify initialization before every read.";
            case CONDITIONAL -> "Compiler reports possible or conditional uninitialized use; verify every incoming control-flow path.";
        };
    }

    public static boolean required(CodeRuleConfig config) {
        return config.severityOverrides().getOrDefault(RULE_ID, CodeSeverity.ADVISORY)
                == CodeSeverity.REQUIRED;
    }
}
