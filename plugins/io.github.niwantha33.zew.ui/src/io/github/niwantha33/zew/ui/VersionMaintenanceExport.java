// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.debug.core.DebugPlugin;

/** Export a conservative local reference draft and trusted offline maintenance tools. */
final class VersionMaintenanceExport {
    private VersionMaintenanceExport() {}

    private static String quote(String value) {
        var out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == '"') out.append('\\').append(c);
            else if (c < 32 || c > 126) out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int)c));
            else out.append(c);
        }
        return out.append('"').toString();
    }

    private static String strings(List<String> values) {
        return "[" + String.join(",", values.stream().map(VersionMaintenanceExport::quote).toList()) + "]";
    }

    private static boolean overlap(Path a, Path b) {
        return a.startsWith(b) || b.startsWith(a);
    }

    static Path export(Path target, Path parent) throws Exception {
        Path root = target.toRealPath();
        Path directory = parent.toRealPath();
        Path workspace = ResourcesPlugin.getWorkspace().getRoot().getLocation().toFile().toPath().toRealPath();
        if (overlap(root, directory) || directory.startsWith(workspace))
            throw new IOException("Choose an external folder, not the installation or Eclipse workspace.");
        var refs = new ArrayList<String>();
        var unresolved = new ArrayList<String>();
        var active = new ArrayList<String>();
        var projects = ResourcesPlugin.getWorkspace().getRoot().getProjects();
        if (projects.length > 10000) throw new IOException("Too many workspace projects for bounded export.");
        // This is always a DRAFT. Other workspaces, linked resources, local
        // locks and launch arguments require independent owner review.
        unresolved.add("Owner review required: external workspaces/projects, linked resources, local project locks and all launch arguments.");
        for (var project : projects) {
            var paths = new ArrayList<String>();
            try {
                var uri = project.getLocationURI();
                if (uri != null && "file".equalsIgnoreCase(uri.getScheme()))
                    paths.add(Path.of(uri).toAbsolutePath().normalize().toString());
                else unresolved.add("Non-local project: " + project.getName());
                String binding = project.getPersistentProperty(ProjectContext.SETUP_ROOT);
                if (binding != null && !binding.isBlank()) {
                    Path bound = Path.of(binding);
                    if (bound.isAbsolute()) paths.add(bound.normalize().toString());
                    else unresolved.add("Relative binding: " + project.getName());
                }
                if (!project.isOpen()) unresolved.add("Closed project: review binding and local files: " + project.getName());
            } catch (Exception error) {
                unresolved.add("Cannot resolve project binding: " + project.getName());
            }
            if (!paths.isEmpty()) refs.add("{\"project\":" + quote(project.getName()) + ",\"paths\":" + strings(paths) + "}");
        }
        var manager = DebugPlugin.getDefault().getLaunchManager();
        var configs = manager.getLaunchConfigurations();
        if (configs.length > 10000) throw new IOException("Too many launch configurations for bounded export.");
        for (var config : configs) unresolved.add("Review launch configuration: " + config.getName());
        if (java.util.Arrays.stream(manager.getLaunches()).anyMatch(launch -> !launch.isTerminated()))
            active.add("Active Eclipse launch");
        if (SetupWizard.isOperationActive() || WorkbenchHandler.isOperationActive() || ToolsDialog.isOperationActive()
                || VersionManagerHandler.isOperationActive()
                || Job.getJobManager().find(ResourcesPlugin.FAMILY_MANUAL_BUILD).length != 0
                || Job.getJobManager().find(ResourcesPlugin.FAMILY_AUTO_BUILD).length != 0)
            active.add("Active setup, manager or build operation");
        String json = "{\"schema\":1,\"complete_known_inventory\":false,\"scope\":"
                + strings(List.of(workspace.toString())) + ",\"unresolved\":" + strings(unresolved)
                + ",\"active_jobs\":" + strings(active) + ",\"references\":[" + String.join(",", refs) + "]}\n";
        if (json.length() > 8 * 1024 * 1024) throw new IOException("Reference draft exceeds limit.");
        Path output = Files.createTempDirectory(directory, "zew-offline-maintenance-");
        for (String file : List.of("installation_lifecycle.py", "profile_recovery.py", "maintenance_console.py")) {
            try (var stream = Activator.getDefault().getBundle().getEntry("tools/" + file).openStream()) {
                Files.copy(stream, output.resolve(file));
            }
        }
        Files.writeString(output.resolve("references-DRAFT.json"), json, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        Files.writeString(output.resolve("README.txt"), """
                Zephyr offline maintenance
                --------------------------
                1. Inspect references-DRAFT.json. It is deliberately incomplete.
                   Review every workspace, closed project, linked resource, local project lock,
                   saved launch configuration and external project using the installation.
                   Include every known absolute dependency path. Resolve missing references;
                   do not simply clear the unresolved list. Save a separate completed JSON
                   with complete_known_inventory=true only after review.
                2. Close Eclipse, all builds, debuggers and external tools. Confirm no active jobs.
                3. From this external folder, run maintenance_console.py with a trusted
                   Python interpreter OUTSIDE the installation being moved.
                4. Review a full plan first. Apply only with exact path and SHA-256 confirmation.
                   The operation moves the installation or profile to sibling quarantine.
                   Keep the receipt. Restore refuses an existing destination.
                   Quarantine is not deletion and does not reclaim disk space.
                This snapshot is not a complete machine-wide dependency scan. Never run
                the maintenance console from the installation being moved.
                """, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        return output;
    }
}
