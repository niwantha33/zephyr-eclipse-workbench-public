// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeOrigin;
import io.github.niwantha33.zew.core.CodeProvenance;
import io.github.niwantha33.zew.core.CodeSignoffAdvisory;
import io.github.niwantha33.zew.core.CodeSignoffGate;
import java.util.ArrayList;
import java.util.Map;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.jface.dialogs.MessageDialog;

/**
 * Advisory sign-off surfacing at flash time. Before a flash starts,
 * the project's AI-written ranges are judged with the same gate the
 * scan command shows, and anything unsigned, unproven or unchecked
 * is surfaced in plain words. The human then chooses: flash anyway,
 * or cancel and review first.
 *
 * <p>Advisory only, never a block. The sign-off sidecar is a local
 * review record, not authenticated approval (RAC-15), so refusing
 * to flash on it would overstate what it proves. With no shell to
 * ask on, the flash proceeds — the advisory must not become a
 * silent gate. Nothing here writes source, config or sidecars, and
 * nothing throws to the flash path: a failure to compute the
 * advisory simply shows nothing, exactly like the scan's verdict.</p>
 *
 * <p>Bounded by the stores themselves: the provenance store caps at
 * 100 files, only files with AI-accepted ranges are scanned, and
 * each scan reuses the bounded per-file check. Same advisory for
 * every vendor's flash path; no target is special-cased.</p>
 */
public final class CodeSignoffFlashAdvisory {
    private CodeSignoffFlashAdvisory() {}

    /**
     * Ask before flashing when the advisory needs attention.
     * Returns true when the flash may proceed: nothing to surface,
     * no shell to ask on, or the human chose to flash anyway.
     * False only when the human cancelled.
     */
    public static boolean confirmFlash(IProject project, Shell shell) {
        try {
            if (project == null || shell == null) return true;
            CodeSignoffAdvisory.Advisory advisory = advisoryFor(project);
            if (!advisory.needsAttention()) return true;
            return MessageDialog.openConfirm(shell, "Zephyr Flash — sign-off advisory",
                    advisory.message());
        } catch (Exception failed) {
            // An advisory that cannot be shown must never stop a flash.
            return true;
        }
    }

    /**
     * The project's advisory: gate verdicts for every file the
     * provenance store records AI-accepted ranges in. A file that
     * is missing, unreadable or oversized counts as unchecked —
     * reported, never silently treated as signed.
     */
    static CodeSignoffAdvisory.Advisory advisoryFor(IProject project) {
        var verdicts = new ArrayList<CodeSignoffGate.Verdict>();
        int unchecked = 0;
        Map<String, CodeProvenance> files = CodeProvenanceFiles.loadStore(project).files();
        for (Map.Entry<String, CodeProvenance> entry : files.entrySet()) {
            if (!hasAiAccepted(entry.getValue())) continue;
            CodeSignoffGate.Verdict verdict = verdictFor(project, entry.getKey());
            if (verdict == null) unchecked++;
            else verdicts.add(verdict);
        }
        return CodeSignoffAdvisory.summarize(verdicts, unchecked);
    }

    private static boolean hasAiAccepted(CodeProvenance provenance) {
        if (provenance == null) return false;
        for (CodeProvenance.Range range : provenance.ranges()) {
            if (range.origin() == CodeOrigin.AI_ACCEPTED) return true;
        }
        return false;
    }

    private static CodeSignoffGate.Verdict verdictFor(IProject project, String relativePath) {
        try {
            IFile file = project.getFile(relativePath);
            if (file == null || !file.exists() || !file.isAccessible()) return null;
            return CodeSignoffCheck.gateFor(file, CodeRuleCheck.checkFile(file));
        } catch (Exception unreadable) {
            return null;
        }
    }
}
