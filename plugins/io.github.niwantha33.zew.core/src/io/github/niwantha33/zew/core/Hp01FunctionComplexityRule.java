// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** HP-01: advisory size and decision indicators for simple free functions. */
final class Hp01FunctionComplexityRule implements CodeRule {
    static final int MAX_CODE_LINES = 40;
    static final int MAX_DECISION_SCORE = 10;
    private static final Set<String> DECISIONS = Set.of("if", "for", "while", "case", "catch", "&&", "||", "?");

    @Override public String id() { return "HP-01"; }
    @Override public String pack() { return "HUMAN-PATTERN"; }
    @Override public String name() { return "One job per function"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.ADVISORY; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        return check(file, lines, null, CodeRuleConfig.defaults());
    }

    @Override
    public List<CodeFinding> check(String file, List<String> lines,
                                   CodeProvenance provenance, CodeRuleConfig config) {
        var source = CodeFunctionStructure.parse(lines);
        if (source == null) return List.of();
        var findings = new ArrayList<CodeFinding>();
        for (var function : source.functions()) {
            inspect(file, source.tokens(), function.nameIndex(), function.start(),
                    function.end(), findings, config.readabilityLimits());
        }
        return findings;
    }

    private void inspect(String file, List<CodeFunctionStructure.Token> tokens, int nameIndex, int start, int end,
                         List<CodeFinding> findings, CodeRuleConfig.ReadabilityLimits limits) {
        int lines = 0;
        int previousLine = -1;
        int score = 1;
        for (int i = start; i < end; i++) {
            var token = tokens.get(i);
            String text = token.text();
            if (!text.equals("{") && !text.equals("}") && !text.equals(";")
                    && token.line() != previousLine) {
                lines++;
                previousLine = token.line();
            }
            if (DECISIONS.contains(text)) score++;
        }
        if (lines <= limits.maxCodeLines() && score <= limits.maxDecisionScore()) return;
        var name = tokens.get(nameIndex);
        findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, name.line(),
                "Review function '" + name.text() + "': " + lines + " code lines (limit "
                        + limits.maxCodeLines() + "), decision score " + score + " (limit "
                        + limits.maxDecisionScore() + "). These are maintainability indicators, not proof of multiple responsibilities.",
                "Consider extracting cohesive operations with clear inputs, outputs and error handling; preserve timing and behavior."));
    }

}
