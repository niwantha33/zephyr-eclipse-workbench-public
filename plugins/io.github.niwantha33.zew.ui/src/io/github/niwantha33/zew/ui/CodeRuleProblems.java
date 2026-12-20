// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeRuleEngine;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;

/**
 * Publishes Responsible AI Code findings as problem markers on one file.
 * Markers are how the findings become editor squiggles and Problems-view
 * rows: the marker type extends the platform problem marker, so the CDT
 * editor draws the squiggle and hovering it shows the message — rule ID,
 * problem and fix — and the Problems view lists the same rows.
 *
 * <p>Only this type's own markers are ever deleted or created. Compiler,
 * builder and user markers are never touched.</p>
 */
public final class CodeRuleProblems {
    public static final String TYPE = Activator.ID + ".codeRuleProblem";
    public static final String RULE_ID = "zew.ruleId";

    private CodeRuleProblems() {}

    /** Replace this file's rule markers with the report's findings. An empty report clears them. */
    public static void replace(IFile file, CodeRuleEngine.Report report,
                               IProgressMonitor monitor) throws CoreException {
        if (file == null || !file.isAccessible() || report == null || monitor.isCanceled()) return;
        var markers = CodeRuleMarkers.from(report);
        ResourcesPlugin.getWorkspace().run(progress -> {
            if (progress.isCanceled()) return;
            file.deleteMarkers(TYPE, false, IResource.DEPTH_ZERO);
            for (var marker : markers) {
                if (progress.isCanceled()) return;
                IMarker created = file.createMarker(TYPE);
                created.setAttribute(IMarker.MESSAGE, marker.message());
                created.setAttribute(IMarker.SEVERITY, "error".equals(marker.severity())
                        ? IMarker.SEVERITY_ERROR : IMarker.SEVERITY_WARNING);
                created.setAttribute(IMarker.LINE_NUMBER, marker.line());
                created.setAttribute(IMarker.LOCATION, marker.location());
                created.setAttribute(RULE_ID, marker.ruleId());
            }
        }, file, IWorkspace.AVOID_UPDATE, monitor);
    }
}
