// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeFinding;
import io.github.niwantha33.zew.core.CodeRuleEngine;
import io.github.niwantha33.zew.core.CodeSeverity;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure mapping from rule-engine findings to editor and Problems-view
 * markers. No Eclipse APIs here, so this mapping is testable in the plain
 * core suite: the Eclipse side only publishes what this class describes.
 *
 * <p>Every marker message names its rule ID, the problem and the fix, so
 * hovering a squiggle in the editor and reading the Problems view show the
 * same text. REQUIRED findings are errors, ADVISORY findings are warnings.
 * The scan output is the engine's plain-language summary followed by one
 * line per finding, so the summary a developer reads is the summary the
 * engine produced.</p>
 */
public final class CodeRuleMarkers {
    /** Files over this size are not checked live or by scan; see the rules document. */
    public static final int MAX_FILE_BYTES = 256 * 1024;
    /** A project scan stops after this many files; the summary says so. */
    public static final int MAX_PROJECT_FILES = 200;

    /** One marker: what the editor draws and what the Problems view lists. */
    public record Marker(String ruleId, int line, String severity, String message, String location) {
        public Marker {
            if (line < 1) throw new IllegalArgumentException("line must be 1-based: " + line);
        }
    }

    private CodeRuleMarkers() {}

    /** All findings in a report, as markers in file order. */
    public static List<Marker> from(CodeRuleEngine.Report report) {
        var markers = new ArrayList<Marker>();
        if (report == null) return markers;
        for (CodeFinding finding : report.findings()) {
            markers.add(new Marker(finding.ruleId(), finding.line(),
                    finding.severity() == CodeSeverity.REQUIRED ? "error" : "warning",
                    messageFor(finding), finding.file() + ":" + finding.line()));
        }
        return List.copyOf(markers);
    }

    /** Marker text: rule ID, problem and fix, so a hover explains itself. */
    public static String messageFor(CodeFinding finding) {
        return "[" + finding.ruleId() + "] " + finding.message() + " Fix: " + finding.fix();
    }

    /**
     * Scan output: the engine summary, one line per finding, then any
     * config warnings. The first line is the plain-language summary the
     * scan command reports to the developer.
     */
    public static String formatReport(CodeRuleEngine.Report report) {
        var out = new StringBuilder(report.summary());
        for (Marker marker : from(report)) {
            out.append("\n  ").append(marker.location()).append(" [").append(marker.ruleId())
                    .append("] ").append(marker.severity()).append(": ").append(marker.message());
        }
        if (!report.configWarnings().isEmpty()) {
            out.append("\nConfig warnings:");
            for (String warning : report.configWarnings()) out.append("\n  ").append(warning);
        }
        return out.toString();
    }

    /** One-line summary for a whole-project scan. */
    public static String projectSummary(String project, int files, int findings, int required) {
        return "Scanned " + files + (files == 1 ? " file" : " files") + " in " + project + ": "
                + findings + (findings == 1 ? " finding" : " findings")
                + " (" + required + " required, " + (findings - required) + " advisory).";
    }

    /** C/C++ source files, the same extensions the CDT editor integration accepts. */
    public static boolean isSourceFile(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".c") || lower.endsWith(".h") || lower.endsWith(".cc")
                || lower.endsWith(".cpp") || lower.endsWith(".cxx") || lower.endsWith(".hh")
                || lower.endsWith(".hpp") || lower.endsWith(".hxx");
    }

    /** True when a byte count is over the check limit; oversized files are skipped, never truncated. */
    public static boolean tooLarge(long bytes) {
        return bytes > MAX_FILE_BYTES;
    }
}
