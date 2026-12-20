// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

/**
 * One Responsible AI Code rule. A rule is a small, single-purpose check over
 * the lines of one source file; it knows nothing about the project, the
 * editor or the network. Adding a rule means adding one class that
 * implements this interface and one line in {@link CodeRuleRegistry}.
 *
 * <p>Rules are deliberately simple and honest about their limits: a rule
 * flags what it can see in the text. A passing scan is not proof of absence
 * of problems — it only means this rule found nothing it recognises.</p>
 */
public interface CodeRule {
    /** Stable ID, e.g. "REL-01". IDs never change and are never reused. */
    String id();

    /** Pack the rule belongs to, e.g. "RELIABILITY". */
    String pack();

    /** Short human-readable name, e.g. "Check every fallible return value". */
    String name();

    /** Severity the rule has unless a project config overrides it. */
    CodeSeverity defaultSeverity();

    /**
     * Check one file. {@code lines} is the file split into lines, in order;
     * findings use 1-based line numbers. Implementations must never throw
     * for any input — unparseable text simply yields no findings.
     */
    List<CodeFinding> check(String file, List<String> lines);

    /**
     * Check one file with its write-time provenance. The default ignores
     * provenance and runs the plain check, so rules that do not need it
     * stay untouched. A rule that does need provenance (R-04) overrides
     * this: {@code provenance} is null when no provenance was supplied,
     * in which case the rule reports nothing — without data it cannot
     * judge. A non-null but empty provenance means "nothing recorded",
     * and every line reads as unknown origin.
     */
    default List<CodeFinding> check(String file, List<String> lines,
                                    CodeProvenance provenance) {
        return check(file, lines);
    }
    /** Rules with project vocabulary or other settings can consume the immutable config. */
    default List<CodeFinding> check(String file, List<String> lines,
                                    CodeProvenance provenance, CodeRuleConfig config) {
        return check(file, lines, provenance);
    }
}
