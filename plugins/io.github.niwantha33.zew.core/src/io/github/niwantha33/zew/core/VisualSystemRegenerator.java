// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Regenerate only a recognized standalone export; user files are never replaced. */
public final class VisualSystemRegenerator {
    private VisualSystemRegenerator() { }
    private static final String DESIGN = "design.zewsystem";
    private static final List<String> MANAGED = List.of("zew_system.c", "zew_system.h", "zew_names.h",
            "CMakeLists.txt", "prj.conf", "GENERATION.txt", DESIGN);
    private static final long MAX_READ = 32L * 1024 * 1024;
    public record Plan(Path root, Map<String, String> before, Map<String, String> replacements,
            Map<String, String> additions, List<String> retainedRemovedSources) {
        public Plan {
            before = Map.copyOf(before); replacements = Map.copyOf(replacements);
            additions = Map.copyOf(additions); retainedRemovedSources = List.copyOf(retainedRemovedSources);
        }
    }
    private static String read(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_READ)
            throw new IOException("Missing, nonregular or oversized export file: " + file);
        return Files.readString(file, StandardCharsets.UTF_8);
    }
    private static boolean exists(Path file) {
        return Files.exists(file, LinkOption.NOFOLLOW_LINKS);
    }
    private static boolean userThread(String name) {
        return name.matches("user_thread_[0-9a-f]{32}\\.c");
    }
    public static Plan plan(Path folder, VisualSystemModel current) throws IOException {
        Path root = folder.toAbsolutePath().normalize();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Select a regular existing export directory.");
        root = root.toRealPath();
        String previousText = read(root.resolve(DESIGN));
        var previous = VisualSystemModel.parse(previousText);
        var oldFiles = VisualSystemGenerator.generate(previous).files();
        var newFiles = VisualSystemGenerator.generate(current).files();
        var before = new LinkedHashMap<String, String>();
        var replacements = new LinkedHashMap<String, String>();
        var additions = new LinkedHashMap<String, String>();
        for (String name : MANAGED) {
            String expected = name.equals(DESIGN) ? previousText : oldFiles.get(name);
            String next = name.equals(DESIGN) ? current.serialize() : newFiles.get(name);
            String actual = read(root.resolve(name));
            if (expected == null || next == null)
                throw new IOException("Unsupported export format: " + name);
            before.put(name, actual);
            if (!actual.equals(next)) {
                if (!actual.equals(expected))
                    throw new IOException("Modified generated file would be replaced: " + name
                            + ". Preserve your edits and reconcile manually.");
                replacements.put(name, next);
            }
        }
        // Existing user files (including main.c) are never opened for writing.
        if (!Files.isRegularFile(root.resolve("main.c"), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Missing or nonregular main.c.");
        for (var entry : newFiles.entrySet()) {
            String name = entry.getKey();
            if (!userThread(name)) continue;
            Path target = root.resolve(name);
            if (oldFiles.containsKey(name)) {
                if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Missing or nonregular existing user source: " + name);
            } else {
                if (exists(target)) throw new IOException("New user source already exists: " + name);
                additions.put(name, entry.getValue());
            }
        }
        var removed = oldFiles.keySet().stream().filter(VisualSystemRegenerator::userThread)
                .filter(name -> !newFiles.containsKey(name)).toList();
        return new Plan(root, before, replacements, additions, removed);
    }
    /** Replan after confirmation. Multi-file changes are not atomic; backup is retained on failure. */
    public static Path apply(Plan approved, VisualSystemModel current) throws IOException {
        Plan actual = plan(approved.root(), current);
        if (!actual.equals(approved)) throw new IOException("Export or design changed; review regeneration again.");
        Path backup = Files.createTempDirectory(actual.root(), ".zew-regeneration-backup-");
        try {
            for (var entry : actual.before().entrySet())
                Files.writeString(backup.resolve(entry.getKey()), entry.getValue(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            for (var entry : actual.additions().entrySet())
                Files.writeString(actual.root().resolve(entry.getKey()), entry.getValue(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            // Snapshot last: do not advertise the new model before managed writes finish.
            for (String name : MANAGED) {
                if (!actual.replacements().containsKey(name)) continue;
                Path target = actual.root().resolve(name);
                if (!read(target).equals(actual.before().get(name)))
                    throw new IOException("File changed during regeneration: " + name);
                Path staged = Files.createTempFile(backup, "new-", ".tmp");
                Files.writeString(staged, actual.replacements().get(name), StandardCharsets.UTF_8);
                Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            return backup;
        } catch (IOException | RuntimeException ex) {
            throw new IOException("Regeneration incomplete. Original managed-file backup: " + backup
                    + ". Inspect before building. " + ex.getMessage(), ex);
        }
    }
}
