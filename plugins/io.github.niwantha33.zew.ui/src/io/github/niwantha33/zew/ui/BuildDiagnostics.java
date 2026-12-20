// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import java.nio.file.Path;
import java.util.regex.Pattern;
import org.eclipse.core.resources.*;
import io.github.niwantha33.zew.core.KconfigFailure;
import io.github.niwantha33.zew.core.InitializationDiagnostic;
import io.github.niwantha33.zew.core.BufferBoundsDiagnostic;
import io.github.niwantha33.zew.core.ResourceLifetimeDiagnostic;
import io.github.niwantha33.zew.core.DeadCodeDiagnostic;
import io.github.niwantha33.zew.core.CodeSeverity;

/** Own only our markers; never delete CDT or user diagnostics. */
final class BuildDiagnostics {
    static final String TYPE = Activator.ID + ".buildProblem";
    private static final Pattern COMPILER = Pattern.compile("^(.+?):(\\d+)(?::(\\d+))?:\\s*(fatal error|error|warning):\\s*(.*)$");
    static void clear(IProject project) throws Exception { project.deleteMarkers(TYPE, true, IResource.DEPTH_INFINITE); }
    static void accept(IProject project, Path build, String line) {
        var match = COMPILER.matcher(line); if (!match.matches()) return;
        var kconfigIssue = KconfigFailure.parse(line);
        try {
            Path root = project.getLocation().toFile().toPath().toRealPath();
            Path source = Path.of(match.group(1)); if (!source.isAbsolute()) source = build.resolve(source);
            source = java.nio.file.Files.exists(source) ? source.toRealPath() : source.toAbsolutePath().normalize();
            IResource resource = project;
            if (source.startsWith(root)) {
                var file = project.getFile(root.relativize(source).toString());
                if (file.exists()) resource = file;
            }
            IMarker marker = resource.createMarker(TYPE);
            String message = kconfigIssue
                    .map(issue -> match.group(5) + "\n" + issue.suggestion())
                    .orElse(match.group(5));
            boolean requiredRule = false;
            if (resource instanceof IFile file && CodeRuleMarkers.isSourceFile(file.getName())) {
                var initialization = InitializationDiagnostic.classify(match.group(5));
                var bounds = BufferBoundsDiagnostic.classify(match.group(5));
                var lifetime = ResourceLifetimeDiagnostic.classify(match.group(5));
                var deadCode = DeadCodeDiagnostic.classify(match.group(5));
                if ((initialization.isPresent() || bounds.isPresent() || lifetime.isPresent() || deadCode.isPresent())
                        && CodeRuleCheck.isZephyrProject(project)) {
                    var config = CodeRuleCheck.configFor(project);
                    String rule = null;
                    String explanation = null;
                    if (initialization.isPresent() && !config.isOff(InitializationDiagnostic.RULE_ID)) {
                        rule = InitializationDiagnostic.RULE_ID;
                        explanation = InitializationDiagnostic.explanation(initialization.get());
                        requiredRule = InitializationDiagnostic.required(config);
                    } else if (bounds.isPresent() && !config.isOff(BufferBoundsDiagnostic.RULE_ID)) {
                        rule = BufferBoundsDiagnostic.RULE_ID;
                        explanation = BufferBoundsDiagnostic.explanation(bounds.get());
                        requiredRule = BufferBoundsDiagnostic.required(config);
                    } else if (lifetime.isPresent() && !config.isOff(ResourceLifetimeDiagnostic.RULE_ID)) {
                        rule = ResourceLifetimeDiagnostic.RULE_ID;
                        explanation = ResourceLifetimeDiagnostic.explanation(lifetime.get());
                        requiredRule = config.severityOverrides().getOrDefault(rule, CodeSeverity.ADVISORY)
                                == CodeSeverity.REQUIRED;
                    } else if (deadCode.isPresent() && !config.isOff(DeadCodeDiagnostic.RULE_ID)) {
                        rule = DeadCodeDiagnostic.RULE_ID;
                        explanation = DeadCodeDiagnostic.explanation(deadCode.get());
                        requiredRule = config.severityOverrides().getOrDefault(rule, CodeSeverity.ADVISORY)
                                == CodeSeverity.REQUIRED;
                    }
                    if (rule != null) {
                        message = "[" + rule + "] " + message + "\n" + explanation
                                + "\nBuild diagnostic; rebuild after changes. Coverage is not established.";
                        marker.setAttribute(CodeRuleProblems.RULE_ID, rule);
                    }
                }
            }
            marker.setAttribute(IMarker.MESSAGE, message);
            // Undefined Kconfig requests abort configuration, so show them as errors
            // even though upstream prints the individual diagnostic as a warning.
            marker.setAttribute(IMarker.SEVERITY, requiredRule || kconfigIssue.isPresent() || !match.group(4).equals("warning")
                    ? IMarker.SEVERITY_ERROR : IMarker.SEVERITY_WARNING);
            marker.setAttribute(IMarker.LINE_NUMBER, Integer.parseInt(match.group(2)));
            marker.setAttribute(IMarker.LOCATION, match.group(1) + ":" + match.group(2));
        } catch (Exception ignored) { /* Console retains complete output when a diagnostic cannot be mapped. */ }
    }
}
