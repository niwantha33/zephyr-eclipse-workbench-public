// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Downloads immutable files into a private new directory and verifies every byte before p2 sees it. */
public final class UpdateStager {
    @FunctionalInterface public interface Fetch {
        byte[] get(ReleaseManifest.Artifact artifact) throws IOException, InterruptedException;
    }
    public Path stage(ReleaseManifest release, Path cache, Fetch fetch, BooleanSupplier cancelled,
            Consumer<String> progress) throws IOException, InterruptedException {
        cache = checkedCache(cache, true);
        Path staging = Files.createTempDirectory(cache, "download-");
        boolean complete = false;
        try {
            for (var artifact : release.artifacts()) {
                if (cancelled.getAsBoolean()) throw new InterruptedIOException("Update cancelled.");
                progress.accept("Downloading and verifying " + artifact.path());
                byte[] bytes = fetch.get(artifact);
                if (bytes.length != artifact.size() || !sha256(bytes).equals(artifact.sha256())) throw new IOException("Integrity check failed for " + artifact.path() + ". Nothing was installed.");
                Path destination = staging.resolve(artifact.path()).normalize();
                if (!destination.startsWith(staging)) throw new IOException("Unsafe update destination.");
                Files.createDirectories(destination.getParent());
                Files.write(destination, bytes, java.nio.file.StandardOpenOption.CREATE_NEW);
            }
            if (cancelled.getAsBoolean()) throw new InterruptedIOException("Update cancelled.");
            Path ready = cache.resolve("ready-" + release.version() + "-" + java.util.UUID.randomUUID());
            Files.move(staging, ready, StandardCopyOption.ATOMIC_MOVE);
            complete = true;
            return ready;
        } finally {
            if (!complete && Files.exists(staging)) {
                try (var files = Files.walk(staging)) {
                    for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
                }
            }
        }
    }

    /**
     * Reuse only an entire ready site matching the currently authenticated
     * manifest. Never repair, overwrite, or remove an earlier ready site.
     */
    public java.util.Optional<Path> findVerified(ReleaseManifest release, Path cache,
            BooleanSupplier cancelled) throws IOException {
        if (cancelled.getAsBoolean()) throw new InterruptedIOException("Update cancelled.");
        if (!Files.exists(cache, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return java.util.Optional.empty();
        cache = checkedCache(cache, false);
        String prefix = "ready-" + release.version() + "-";
        var expected = new java.util.HashMap<String, ReleaseManifest.Artifact>();
        for (var artifact : release.artifacts()) expected.put(artifact.path(), artifact);
        try (var candidates = Files.newDirectoryStream(cache, prefix + "*")) {
            int inspected = 0;
            for (var candidate : candidates) {
                if (cancelled.getAsBoolean()) throw new InterruptedIOException("Update cancelled.");
                if (++inspected > 100) break;
                if (!Files.isDirectory(candidate, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        || !candidate.equals(candidate.toRealPath())) continue;
                var seen = new java.util.HashSet<String>();
                boolean valid = true;
                // The format permits only root metadata and one directory level.
                try (var entries = Files.walk(candidate, 3)) {
                    var iterator = entries.iterator();
                    int count = 0;
                    while (iterator.hasNext()) {
                        if (cancelled.getAsBoolean()) throw new InterruptedIOException("Update cancelled.");
                        Path path = iterator.next();
                        if (path.equals(candidate)) continue;
                        String name = candidate.relativize(path).toString().replace(java.io.File.separatorChar, '/');
                        if (++count > 102 || Files.isSymbolicLink(path) || !path.equals(path.toRealPath())) {
                            valid = false; break;
                        }
                        if (Files.isDirectory(path)) {
                            if (!name.equals("plugins") && !name.equals("features")) { valid = false; break; }
                            continue;
                        }
                        var artifact = expected.get(name);
                        if (!Files.isRegularFile(path) || artifact == null || !seen.add(name)
                                || Files.size(path) != artifact.size()) { valid = false; break; }
                        byte[] bytes;
                        try (var input = Files.newInputStream(path)) {
                            bytes = input.readNBytes((int) artifact.size() + 1);
                        }
                        if (bytes.length != artifact.size() || !sha256(bytes).equals(artifact.sha256())) {
                            valid = false; break;
                        }
                    }
                } catch (java.nio.file.NoSuchFileException | java.io.UncheckedIOException error) {
                    valid = false;
                }
                if (valid && seen.equals(expected.keySet())) return java.util.Optional.of(candidate);
            }
        }
        return java.util.Optional.empty();
    }

    /** Resolve Windows short-name aliases while rejecting links and junctions. */
    private static Path checkedCache(Path requested, boolean create) throws IOException {
        Path absolute = requested.toAbsolutePath().normalize();
        Path current = absolute.getRoot();
        if (current == null) throw new IOException("Unsafe update cache directory.");
        for (Path part : absolute) {
            current = current.resolve(part);
            if (create && !Files.exists(current, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                try { Files.createDirectory(current); }
                catch (java.nio.file.FileAlreadyExistsException concurrent) { /* validate below */ }
            }
            var attributes = Files.readAttributes(current, java.nio.file.attribute.BasicFileAttributes.class,
                    java.nio.file.LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink() || attributes.isOther() || !attributes.isDirectory())
                throw new IOException("Unsafe update cache directory.");
        }
        return absolute.toRealPath();
    }

    public static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
