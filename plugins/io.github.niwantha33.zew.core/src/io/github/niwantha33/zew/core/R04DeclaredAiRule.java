// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;

/**
 * R-04 — AI-written code is declared. Reports lines whose origin is
 * unknown, so a developer is asked to confirm what they are — never to
 * accuse them of being AI-written.
 *
 * <p>How it decides: only write-time provenance counts. Lines the IDE saw
 * accepted from AI carry their label and pass. Lines typed or pasted pass.
 * Lines with no record get one advisory finding per contiguous unknown
 * range: "origin unknown — confirm whether this was typed, pasted, or
 * accepted from AI". Nothing here guesses AI authorship from how the
 * code looks; a detector that did would wrongly accuse tidy human code,
 * and renaming a variable would defeat it.</p>
 *
 * <p>Starts ADVISORY in v1.0, not Required: every line written before
 * provenance tracking existed has no record, so a Required default would
 * turn every existing file into errors overnight. The backward-compat
 * contract says new rules start Advisory; a team that wants it blocking
 * raises it to Required in their .zew-rules. When no provenance is
 * supplied at all (null), the rule reports nothing — without data it
 * cannot judge. The editor always supplies provenance, even if empty.</p>
 */
final class R04DeclaredAiRule implements CodeRule {
    /** At most this many unknown ranges are reported per file. */
    static final int MAX_UNKNOWN_RANGES = 50;

    @Override public String id() { return "R-04"; }
    @Override public String pack() { return "RESPONSIBLE"; }
    @Override public String name() { return "AI-written code is declared"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.ADVISORY; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        return check(file, lines, null);
    }

    @Override
    public List<CodeFinding> check(String file, List<String> lines, CodeProvenance provenance) {
        var findings = new ArrayList<CodeFinding>();
        if (provenance == null || lines == null || lines.isEmpty()) return findings;
        int line = 1;
        while (line <= lines.size() && findings.size() < MAX_UNKNOWN_RANGES) {
            if (provenance.originAt(line) != CodeOrigin.UNKNOWN) { line++; continue; }
            int end = line;
            while (end + 1 <= lines.size()
                    && provenance.originAt(end + 1) == CodeOrigin.UNKNOWN) end++;
            findings.add(unknown(file, line, end));
            line = end + 1;
        }
        return findings;
    }

    private CodeFinding unknown(String file, int firstLine, int lastLine) {
        String range = firstLine == lastLine ? "line " + firstLine
                : "lines " + firstLine + "-" + lastLine;
        return new CodeFinding(id(), pack(), defaultSeverity(), file, firstLine,
                "Origin unknown — " + range + " have no write-time record. "
                        + "Confirm whether they were typed, pasted, or accepted from AI.",
                "Review the lines and record their origin; the sign-off step "
                        + "will ask you to confirm any AI-written code.");
    }
}
