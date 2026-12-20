// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** HP-06: depth of recognized braced control constructs, not raw brace depth. */
final class Hp06ControlNestingRule implements CodeRule {
    private static final Set<String> CONDITIONAL = Set.of("if", "for", "while", "switch", "catch");
    private static final Set<String> DIRECT = Set.of("else", "do", "try");

    @Override public String id() { return "HP-06"; }
    @Override public String pack() { return "HUMAN-PATTERN"; }
    @Override public String name() { return "Keep nesting shallow"; }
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
        int limit = config.readabilityLimits().maxNesting();
        for (var function : source.functions()) {
            var tokens = source.tokens();
            var activeEnds = new ArrayDeque<Integer>();
            int deepest = 0;
            int deepestLine = tokens.get(function.nameIndex()).line();
            for (int i = function.start(); i < function.end(); i++) {
                while (!activeEnds.isEmpty() && i >= activeEnds.peek()) activeEnds.pop();
                var token = tokens.get(i);
                int open = controlBody(source, i, function.end());
                if (open >= 0) {
                    activeEnds.push(source.pairs()[open]);
                    if (activeEnds.size() > deepest) {
                        deepest = activeEnds.size();
                        deepestLine = token.line();
                    }
                    // Do not count tokens from the condition as nested statements.
                    i = open;
                } else if (token.text().equals("(") || token.text().equals("[")) {
                    i = source.pairs()[i];
                }
            }
            if (deepest > limit) {
                String name = tokens.get(function.nameIndex()).text();
                findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, deepestLine,
                        "Review function '" + name + "': recognized control nesting depth "
                                + deepest + " exceeds limit " + limit + ".",
                        "Consider guard clauses or cohesive helpers; preserve cleanup, timing and control-flow behavior."));
            }
        }
        return findings;
    }

    private static int controlBody(CodeFunctionStructure.Source source, int index, int end) {
        var tokens = source.tokens();
        String text = tokens.get(index).text();
        int open = index + 1;
        if (CONDITIONAL.contains(text)) {
            if (!CodeFunctionStructure.at(tokens, open, "(")) return -1;
            open = source.pairs()[open] + 1;
        } else if (!DIRECT.contains(text)) {
            return -1;
        }
        // Unbraced statements are outside this metric. An else-if chain is
        // recognized at its if token, not as two nested control constructs.
        return open < end && CodeFunctionStructure.at(tokens, open, "{")
                && source.pairs()[open] < end ? open : -1;
    }
}
