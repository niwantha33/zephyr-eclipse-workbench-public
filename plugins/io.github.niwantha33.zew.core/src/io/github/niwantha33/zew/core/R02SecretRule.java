// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * R-02 — No secrets in code. Flags obvious embedded secrets: a secret-named
 * variable assigned a string literal, a PEM private-key block, and a Bearer
 * token written into a string.
 *
 * <p>Honest limit: this is a pattern check, not a secret detector. It finds
 * the careless cases — a key pasted into source. It cannot find secrets
 * that are built up at run time, split across pieces, or fetched from
 * elsewhere, and a short or oddly-named value can slip past it. A passing
 * scan is not proof that a file holds no secrets. Comments are stripped
 * before matching, so a secret mentioned in a comment is not flagged —
 * only a secret actually assigned in code.</p>
 */
final class R02SecretRule implements CodeRule {
    private static final Pattern SECRET_ASSIGNMENT = Pattern.compile(
            "(?i)\\b(?:password|passwd|pwd|api[_-]?key|apikey|secret|token|private[_-]?key|"
            + "client[_-]?secret|access[_-]?key|auth[_-]?token)\\b"
            + "(?:\\s*\\[\\s*[0-9]*\\s*\\])?\\s*=\\s*\"((?:\\\\[^\\r\\n]|[^\"\\\\\\r\\n])*+)\"");
    private static final Pattern PEM_PRIVATE_KEY = Pattern.compile(
            "-----BEGIN [A-Z ]*PRIVATE KEY-----");
    private static final Pattern BEARER_TOKEN = Pattern.compile(
            "(?i)Bearer\\s+[A-Za-z0-9\\-_.]{10,}");

    @Override public String id() { return "R-02"; }
    @Override public String pack() { return "RESPONSIBLE"; }
    @Override public String name() { return "No secrets in code"; }
    @Override public CodeSeverity defaultSeverity() { return CodeSeverity.REQUIRED; }

    @Override
    public List<CodeFinding> check(String file, List<String> lines) {
        var findings = new ArrayList<CodeFinding>();
        // Keep string literals: the secret is inside them. Strip comments only.
        var cleaned = CodeLineCleaning.clean(lines, true);
        for (int i = 0; i < cleaned.size(); i++) {
            String line = cleaned.get(i);
            if (hasSecretAssignment(line)) {
                findings.add(secret(file, i + 1,
                        "Possible embedded secret: a secret-named value is assigned "
                        + "a literal string."));
            } else if (PEM_PRIVATE_KEY.matcher(line).find()) {
                findings.add(secret(file, i + 1,
                        "Possible embedded secret: a private key block is in the source."));
            } else if (BEARER_TOKEN.matcher(line).find()) {
                findings.add(secret(file, i + 1,
                        "Possible embedded secret: a Bearer token is written into the source."));
            }
        }
        return findings;
    }

    /** Preserve the eight-source-character threshold, including escape spelling. */
    private static boolean hasSecretAssignment(String line) {
        var matches = SECRET_ASSIGNMENT.matcher(line);
        while (matches.find()) {
            if (matches.end(1) - matches.start(1) >= 8) return true;
        }
        return false;
    }

    private CodeFinding secret(String file, int line, String message) {
        return new CodeFinding(id(), pack(), defaultSeverity(), file, line, message,
                "Move the secret out of the source — load it from secure storage "
                + "or a build-time secret, and never commit it.");
    }
}
