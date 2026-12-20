// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.IResourceChangeListener;
import org.eclipse.core.resources.IResourceDelta;
import org.eclipse.core.resources.IResourceDeltaVisitor;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.resources.WorkspaceJob;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;

/**
 * Live check: re-checks saved C/C++ files in Zephyr projects and refreshes
 * their rule markers. Runs on save only — POST_CHANGE deltas with changed
 * content — never on keystrokes. Only the implemented rules run here,
 * so a save stays fast; the full scan is the Scan command.
 *
 * <p>Marker-only deltas are ignored, so publishing markers never
 * re-triggers a check. A file that cannot be read, or is over the size
 * limit, is skipped silently; the Scan command reports such files. The
 * check is silent otherwise: no dialogs, no status-line writes.</p>
 */
public final class CodeRuleSaveCheck implements IResourceChangeListener {
    public static final Object FAMILY = new Object();

    @Override public void resourceChanged(IResourceChangeEvent event) {
        if (event.getType() != IResourceChangeEvent.POST_CHANGE || event.getDelta() == null) return;
        var changed = new ArrayList<IFile>();
        try {
            event.getDelta().accept((IResourceDeltaVisitor) delta -> {
                IResource resource = delta.getResource();
                if (resource instanceof IFile file
                        && (delta.getKind() == IResourceDelta.ADDED
                                || delta.getKind() == IResourceDelta.CHANGED)
                        && (delta.getFlags() & IResourceDelta.CONTENT) != 0
                        && CodeRuleMarkers.isSourceFile(file.getName())
                        && !file.isDerived()
                        && !underBuild(file)
                        && CodeRuleCheck.isZephyrProject(file.getProject())) {
                    changed.add(file);
                }
                return true;
            });
        } catch (CoreException ignored) {
            return;
        }
        if (changed.isEmpty()) return;
        var job = new WorkspaceJob("Re-check Responsible AI Code rules") {
            @Override public boolean belongsTo(Object family) {
                return family == FAMILY;
            }

            @Override public IStatus runInWorkspace(IProgressMonitor monitor) {
                for (IFile file : changed) {
                    if (monitor.isCanceled()) return Status.CANCEL_STATUS;
                    try {
                        CodeRuleCheck.publish(file, CodeRuleCheck.checkFile(file), monitor);
                    } catch (Exception unreadable) {
                        // One unreadable or oversized file must not stop the rest.
                    }
                }
                return Status.OK_STATUS;
            }
        };
        job.setRule(ResourcesPlugin.getWorkspace().getRoot());
        job.setSystem(true);
        job.setPriority(Job.DECORATE);
        job.schedule();
    }

    /** Generated output is not source; the Scan command skips it the same way. */
    private static boolean underBuild(IFile file) {
        for (String segment : file.getProjectRelativePath().segments()) {
            if ("build".equals(segment)) return true;
        }
        return false;
    }
}
