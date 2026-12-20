// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.Objects;

/**
 * One rule finding: the rule that fired, where, and how to fix it. Every
 * finding names its rule ID, so a developer can look the rule up in the
 * rules document and learn the standard while fixing the code.
 */
public record CodeFinding(String ruleId, String pack, CodeSeverity severity,
                          String file, int line, String message, String fix) {
    public CodeFinding {
        Objects.requireNonNull(ruleId);
        Objects.requireNonNull(pack);
        Objects.requireNonNull(severity);
        Objects.requireNonNull(file);
        Objects.requireNonNull(message);
        Objects.requireNonNull(fix);
        if (line < 1) throw new IllegalArgumentException("line must be 1-based: " + line);
    }

    /** Same finding with a different effective severity (a project override). */
    public CodeFinding withSeverity(CodeSeverity effective) {
        return new CodeFinding(ruleId, pack, effective, file, line, message, fix);
    }
}
