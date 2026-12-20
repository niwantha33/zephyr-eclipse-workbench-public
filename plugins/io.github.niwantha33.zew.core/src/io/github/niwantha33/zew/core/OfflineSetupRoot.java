// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;

/** Offline retry must never bootstrap tools, overwrite a completed setup or escape its root. */
public final class OfflineSetupRoot {
    private OfflineSetupRoot() {}

    public static void verify(Path root, String marker) throws IOException {
        Path base = root.toAbsolutePath().normalize();
        if (!Files.isDirectory(base) || !base.equals(base.toRealPath()))
            throw new IOException("Choose the existing real managed installation folder, not a link.");
        Path ownership = member(base, ".zew-managed", false);
        if (!Files.readString(ownership).equals(marker))
            throw new IOException("Offline retry requires the pinned starter setup.");
        if (Files.exists(base.resolve(".zew-ready"), java.nio.file.LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Existing completed setup preserved; offline retry is for interrupted setup only.");
        member(base, "python/python.exe", false);
        member(base, "python/.zew-managed-python", false);
        member(base, "git/cmd/git.exe", false);
        member(base, "workspace/zephyr", true);
        member(base, "cache", true);
        // Existing installer and lock destinations must not redirect writes.
        for (String name : new String[] {"installer", ".zew-install.lock", "installer/setup.py",
                "installer/setup-lock.json", "installer/managed_sitecustomize.py", "installer/setup-licences.txt"}) {
            Path p = base.resolve(name);
            if (Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    && (Files.isSymbolicLink(p) || !p.equals(p.toRealPath())))
                throw new IOException("Unsafe setup member: " + name);
        }
    }

    private static Path member(Path base, String name, boolean directory) throws IOException {
        Path path = base.resolve(name);
        if (!(directory ? Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        : Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                || Files.isSymbolicLink(path) || !path.equals(path.toRealPath()))
            throw new IOException("Offline retry requires a local managed member: " + name);
        return path;
    }

    /** Managed setup subprocesses use selected tools and OS directories, never the ambient tool PATH. */
    public static Map<String, String> bootstrapEnvironment(Path root, Map<String, String> host) {
        var env = new ProcessEnvironment(true);
        var search = new LinkedHashSet<String>();
        Path base = root.toAbsolutePath().normalize();
        search.add(base.resolve("python").toString());
        search.add(base.resolve("python/Scripts").toString());
        search.add(base.resolve("git/cmd").toString());
        host.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase("SystemRoot"))
                .findFirst().ifPresent(e -> {
                    Path windows = Path.of(e.getValue());
                    if (windows.isAbsolute()) {
                        search.add(windows.resolve("System32").toString());
                        search.add(windows.toString());
                    }
                });
        env.put("PATH", String.join(File.pathSeparator, search));
        env.put("PYTHONNOUSERSITE", "1");
        env.put("GIT_TERMINAL_PROMPT", "0");
        return env;
    }
}
