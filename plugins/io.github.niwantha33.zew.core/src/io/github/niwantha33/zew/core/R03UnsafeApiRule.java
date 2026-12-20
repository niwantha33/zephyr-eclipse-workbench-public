// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;

/** Advisory review of call-shaped tokens for the exact policy names. */
final class R03UnsafeApiRule implements CodeRule {
    private static final int MAX_FINDINGS = 512;

    @Override public String id() { return "R-03"; }
    @Override public String pack() { return "RESPONSIBLE"; }
    @Override public String name() { return "No unsafe functions"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.ADVISORY; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        var source = CodeFunctionStructure.parse(lines);
        if (source == null) return List.of();
        var findings = new ArrayList<CodeFinding>();
        var tokens = source.tokens();
        for (var function : source.functions()) {
            for (int i = function.start(); i < function.end(); i++) {
                var token = tokens.get(i);
                var policy = UnsafeApiPolicy.ENTRIES.get(token.text());
                if (policy == null || !CodeFunctionStructure.at(tokens, i + 1, "(")
                        || !isSupportedQualification(tokens, i)) continue;
                int close = source.pairs()[i + 1];
                if (close >= function.end()) continue;
                findings.add(new CodeFinding(id(), pack(), defaultSeverity(), file, token.line(),
                        "Review possible " + token.text() + "(...) use: " + policy.risk()
                                + " (unsafe API policy v" + UnsafeApiPolicy.VERSION + ").",
                        policy.guidance()));
                if (findings.size() >= MAX_FINDINGS) return findings;
            }
        }
        return findings;
    }

    /** Member and unrelated namespace names are not assumed to be libc APIs. */
    private static boolean isSupportedQualification(List<CodeFunctionStructure.Token> tokens, int i) {
        if (CodeFunctionStructure.at(tokens, i - 1, ".")
                || CodeFunctionStructure.at(tokens, i - 1, "->")) return false;
        if (!CodeFunctionStructure.at(tokens, i - 1, "::")) return true;
        return CodeFunctionStructure.at(tokens, i - 2, "std")
                && !CodeFunctionStructure.at(tokens, i - 3, "::")
                && !CodeFunctionStructure.at(tokens, i - 3, ".")
                && !CodeFunctionStructure.at(tokens, i - 3, "->");
    }
}
