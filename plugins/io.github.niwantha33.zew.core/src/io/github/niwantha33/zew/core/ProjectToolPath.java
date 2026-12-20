// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.File;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** Tool search path for subprocesses using a selected Zephyr project environment. */
public final class ProjectToolPath {
    private ProjectToolPath() {}

    public static String resolve(Properties settings, Map<String, String> host, boolean isolatedWindowsBuild) {
        String root = settings.getProperty("zew.setupRoot", "");
        if (isolatedWindowsBuild && !root.isBlank()) {
            Path selectedRoot = Path.of(root);
            if (!selectedRoot.isAbsolute() || !selectedRoot.normalize().equals(selectedRoot))
                throw new IllegalArgumentException("Managed setup root must be absolute");
            for (String key : List.of("python", "tools.cmake", "tools.ninja", "tools.git", "tools.sdk")) {
                String value = settings.getProperty(key, "");
                if (value.isBlank())
                    throw new IllegalArgumentException("Missing managed path: " + key);
                requireInside(selectedRoot, Path.of(value), key);
            }
            for (String suffix : List.of("hosttools/bin", "hosttools/usr/bin"))
                requireInside(selectedRoot, Path.of(settings.getProperty("tools.sdk")).resolve(suffix), suffix);
            if (settings.getProperty("zew.qualifiedProfile", "").isBlank()) {
                for (String suffix : List.of("board-python/esp32s3/Scripts", "board-python/esp32s3/bin"))
                    requireInside(selectedRoot, selectedRoot.resolve(suffix), suffix);
            }
            String workspace = settings.getProperty("workspace", "");
            if (!workspace.isBlank()) {
                requireInside(selectedRoot, Path.of(workspace), "workspace");
                requireInside(selectedRoot, Path.of(workspace).resolve("zephyr"), "Zephyr source");
            }
        }
        var paths = new LinkedHashSet<String>();
        for (String key : List.of("tools.cmake", "tools.ninja", "tools.git", "python", "tools.dtc")) {
            String executable = settings.getProperty(key, "");
            if (!executable.isBlank()) {
                Path selected = Path.of(executable);
                if (isolatedWindowsBuild && (!selected.isAbsolute()
                        || selected.toString().contains(File.pathSeparator)))
                    throw new IllegalArgumentException("Invalid explicit tool path: " + key);
                paths.add(selected.getParent().toString());
            }
        }
        Path sdk = Path.of(settings.getProperty("tools.sdk"));
        paths.add(sdk.resolve("hosttools/bin").toString());
        paths.add(sdk.resolve("hosttools/usr/bin").toString());
        if (!root.isBlank() && settings.getProperty("zew.qualifiedProfile", "").isBlank()) {
            paths.add(Path.of(root, "board-python/esp32s3/Scripts").toString());
            paths.add(Path.of(root, "board-python/esp32s3/bin").toString());
        }
        if (isolatedWindowsBuild) {
            String systemRoot = environmentValue(host, "SystemRoot");
            if (!systemRoot.isBlank() && Path.of(systemRoot).isAbsolute()) {
                Path windows = Path.of(systemRoot);
                paths.add(windows.resolve("System32").toString());
                paths.add(windows.toString());
            }
        } else {
            String inherited = environmentValue(host, "PATH");
            if (!inherited.isBlank()) paths.add(inherited);
        }
        return String.join(File.pathSeparator, paths);
    }

    // Check existing ancestors as well as lexical paths. Optional absent
    // search directories remain supported, but redirected ancestors do not.
    private static void requireInside(Path root, Path path, String label) {
        if (!path.isAbsolute() || !path.normalize().equals(path) || path.toString().contains(File.pathSeparator)
                || path.normalize().equals(root.normalize())
                || !path.normalize().startsWith(root.normalize()))
            throw new IllegalArgumentException("Managed path outside selected setup: " + label);
        try {
            Path realRoot = existingIdentity(root);
            Path realPath = existingIdentity(path);
            if (realPath.equals(realRoot) || !realPath.startsWith(realRoot))
                throw new IllegalArgumentException("Redirected managed path: " + label);
        } catch (java.io.IOException failure) {
            throw new IllegalArgumentException("Cannot verify managed path: " + label, failure);
        }
    }

    private static Path existingIdentity(Path path) throws java.io.IOException {
        Path current = path.normalize();
        while (!java.nio.file.Files.exists(current, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            current = current.getParent();
            if (current == null) throw new java.io.IOException("No existing ancestor");
        }
        return current.toRealPath().resolve(current.relativize(path.normalize())).normalize();
    }

    private static String environmentValue(Map<String, String> host, String name) {
        return host.entrySet().stream().filter(entry -> entry.getKey().equalsIgnoreCase(name))
                .map(Map.Entry::getValue).findFirst().orElse("");
    }
}
