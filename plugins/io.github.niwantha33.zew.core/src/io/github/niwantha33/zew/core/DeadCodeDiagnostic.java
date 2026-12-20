// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.Optional;
import java.util.regex.Pattern;

/** HP-05 compiler evidence for the selected translation unit, not a deletion decision. */
public final class DeadCodeDiagnostic {
    public static final String RULE_ID = "HP-05";
    private static final int MAX_MESSAGE_CHARS = 8192;
    private static final Pattern OPTION = Pattern.compile(
            " \\[-W(?:error=)?(unused-function|unused-variable|unused-parameter|unused-but-set-variable|unused-but-set-parameter|unused-const-variable(?:=[12]?)?|unused-label|unused-private-field|unreachable-code(?:-return|-break|-loop-increment)?|switch-unreachable)\\]$");

    public enum Kind { UNUSED_FUNCTION, UNUSED_OBJECT, UNUSED_PARAMETER, DEAD_STORE, UNUSED_LABEL, UNREACHABLE }

    private DeadCodeDiagnostic() {}

    public static Optional<Kind> classify(String message) {
        if (message == null || message.length() > MAX_MESSAGE_CHARS
                || message.chars().anyMatch(c -> (Character.isISOControl(c) && c != '\t') || c == 0x2028 || c == 0x2029)) {
            return Optional.empty();
        }
        var match = OPTION.matcher(message.stripTrailing());
        if (!match.find() || message.substring(0, match.start()).isBlank()) return Optional.empty();
        String option = match.group(1);
        if (option.startsWith("unused-const-variable")) return Optional.of(Kind.UNUSED_OBJECT);
        if (option.startsWith("unreachable-code")) return Optional.of(Kind.UNREACHABLE);
        return switch (option) {
            case "unused-function" -> Optional.of(Kind.UNUSED_FUNCTION);
            case "unused-variable", "unused-private-field" -> Optional.of(Kind.UNUSED_OBJECT);
            case "unused-parameter" -> Optional.of(Kind.UNUSED_PARAMETER);
            case "unused-but-set-variable", "unused-but-set-parameter" -> Optional.of(Kind.DEAD_STORE);
            case "unused-label" -> Optional.of(Kind.UNUSED_LABEL);
            case "switch-unreachable" -> Optional.of(Kind.UNREACHABLE);
            default -> Optional.empty();
        };
    }

    public static String explanation(Kind kind) {
        return switch (kind) {
            case UNUSED_FUNCTION -> "Compiler reports an unused function in this build; verify other configurations, callbacks and linker references before removal.";
            case UNUSED_OBJECT -> "Compiler reports an unused object in this build; check volatile access, initialization effects and configuration-specific use.";
            case UNUSED_PARAMETER -> "Compiler reports an unused parameter; preserve callback signatures and public interfaces when intentional.";
            case DEAD_STORE -> "Compiler reports a value set but not used; review intended data flow and side effects before changing assignments.";
            case UNUSED_LABEL -> "Compiler reports an unused label; verify conditional cleanup and other build configurations.";
            case UNREACHABLE -> "Compiler reports unreachable code in this build; review control flow and conditional configuration before changing it.";
        };
    }
}
