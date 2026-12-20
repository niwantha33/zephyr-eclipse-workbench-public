// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeExplainBack;
import io.github.niwantha33.zew.core.CodeRuleEngine;
import io.github.niwantha33.zew.core.CodeSignoff;
import io.github.niwantha33.zew.core.CodeSignoffGate;
import java.util.List;
import org.eclipse.core.resources.IFile;

/**
 * Shared sign-off checking used by the Sign Off command and the Scan
 * command. The gate reuses the rule scan — it never runs a second one:
 * callers that already have a report pass it in.
 *
 * <p>Everything here is fail-closed and never throws: a file that
 * cannot be read, a verdict that cannot be computed, or a sign-off
 * that cannot be recorded simply does not happen, and the caller shows
 * the scan alone or reports the failure. Sign-offs are bound to the
 * saved file's content — sign off only after saving, and the record
 * goes stale if the code changes afterwards.</p>
 */
public final class CodeSignoffCheck {
    private CodeSignoffCheck() {}

    /**
     * Gate verdict for a saved file, from a report the caller already
     * computed. Returns null when the verdict cannot be computed — the
     * caller then shows the scan alone.
     */
    public static CodeSignoffGate.Verdict gateFor(IFile file, CodeRuleEngine.Report report) {
        try {
            if (file == null || report == null) return null;
            String content = CodeRuleCheck.readSavedContent(file);
            List<String> lines = List.of(content.split("\\R", -1));
            return CodeSignoffGate.check(report.file(), lines,
                    CodeProvenanceFiles.provenanceFor(file),
                    CodeSignoffFiles.signoffFor(file), report);
        } catch (Exception failed) {
            return null;
        }
    }

    /**
     * Sign one AI-written range of a saved file: record who reviewed
     * it, what they were asked, and their answer. The record is bound
     * to the saved content's hash, so editing the code afterwards
     * invalidates it. Returns true when the sign-off was recorded.
     */
    public static boolean sign(IFile file, int firstLine, int lastLine, String signer,
                               String question, String answer) {
        try {
            if (file == null) return false;
            if (!CodeExplainBack.acceptsAnswer(answer)) return false;
            String content = CodeRuleCheck.readSavedContent(file);
            List<String> lines = List.of(content.split("\\R", -1));
            String path = file.getProjectRelativePath().toPortableString();
            CodeSignoff signoff = CodeSignoffFiles.signoffFor(file);
            if (!signoff.sign(firstLine, lastLine, lines, signer, question, answer)) {
                return false;
            }
            CodeSignoffFiles.saveFile(file.getProject(), path, signoff);
            return true;
        } catch (Exception failed) {
            return false;
        }
    }

    /** The current user name for the sign-off record, or "unknown". */
    public static String currentSigner() {
        String user = System.getProperty("user.name");
        return user == null || user.isBlank() ? "unknown" : user.trim();
    }
}
