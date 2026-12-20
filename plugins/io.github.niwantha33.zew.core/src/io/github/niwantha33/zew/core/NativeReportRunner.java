// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Explicitly authorized native reports for a selected, already built Ninja image. */
public final class NativeReportRunner {
    private static final long FILE_LIMIT = 128L * 1024 * 1024;
    private static final int CACHE_LIMIT = 8 * 1024 * 1024;
    private static final Duration TIMEOUT = Duration.ofSeconds(120);

    public enum Target {
        RAM("ram_report"), ROM("rom_report"), KCONFIG_TRACE("traceconfig"), HARDEN("hardenconfig");
        private final String name;
        Target(String name) { this.name = name; }
        public String nativeName() { return name; }
    }

    /** Merged native output is untrusted local text, not structured or verified evidence. */
    public record Report(Target target, String state, int exitCode, boolean truncated,
            Map<String, String> before, Map<String, String> after, String untrustedOutput) {}

    @FunctionalInterface
    interface Execution {
        ProcessRunner.Result run(List<String> command, Path cwd, Duration timeout,
                BooleanSupplier cancelled, Map<String, String> environment)
                throws IOException, InterruptedException;
    }

    private final Execution execution;

    public NativeReportRunner() {
        this((command, cwd, timeout, cancelled, environment) ->
                new ProcessRunner().run(command, cwd, timeout, cancelled, line -> {}, environment));
    }

    NativeReportRunner(Execution execution) { this.execution = execution; }

    /**
     * Caller must select the managed environment and obtain explicit workspace trust
     * and run authorization. Ninja build recipes can execute arbitrary workspace code;
     * this is not a sandbox and the fixed target list is not a trust substitute.
     */
    public Report run(Path imageBuild, Path selectedNinja, Target target,
            Map<String, String> selectedEnvironment, boolean authorized,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        if (!authorized) throw new IOException("Explicit trusted-workspace report authorization required.");
        if (target == null || cancelled == null) throw new IllegalArgumentException("Target and cancellation required.");
        checkCancelled(cancelled);
        var environment = new ProcessEnvironment(true);
        var keys = new java.util.HashSet<String>();
        for (var entry : selectedEnvironment.entrySet()) {
            if (entry.getKey().isBlank() || entry.getValue() == null
                    || !keys.add(entry.getKey().toUpperCase(Locale.ROOT)))
                throw new IOException("Invalid or ambiguous selected environment.");
            environment.put(entry.getKey(), entry.getValue());
        }
        if (environment.entrySet().stream().noneMatch(e -> e.getKey().equalsIgnoreCase("PATH")
                && !e.getValue().isBlank()))
            throw new IOException("Explicit managed PATH required.");
        if (!imageBuild.isAbsolute() || !selectedNinja.isAbsolute())
            throw new IOException("Select absolute build and Ninja paths.");
        Path build = imageBuild.toRealPath();
        Path ninja = selectedNinja.toRealPath();
        if (!Files.isDirectory(build) || !Files.isRegularFile(ninja))
            throw new IOException("Selected build or Ninja is unavailable.");
        Map<String, String> before = snapshot(build, ninja, cancelled);
        checkCancelled(cancelled);
        var result = execution.run(List.of(ninja.toString(), "-C", build.toString(),
                target.nativeName()), build, TIMEOUT, cancelled, environment);
        checkCancelled(cancelled);
        Map<String, String> after = snapshot(build, ninja, cancelled);
        String state = !before.equals(after) ? "inputs-changed"
                : result.exitCode() != 0 ? "failed"
                : result.truncated() ? "truncated" : "native-success";
        return new Report(target, state, result.exitCode(), result.truncated(),
                before, after, result.output());
    }

    private static void checkCancelled(BooleanSupplier cancelled) throws InterruptedIOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("Operation cancelled.");
    }

    private static Map<String, String> snapshot(Path build, Path ninja,
            BooleanSupplier cancelled) throws IOException {
        var cache = build.resolve("CMakeCache.txt");
        regular(cache);
        byte[] bytes;
        try (var stream = Files.newInputStream(cache)) {
            bytes = stream.readNBytes(CACHE_LIMIT + 1);
        }
        if (bytes.length > CACHE_LIMIT) throw new IOException("CMake cache exceeds limit.");
        String text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        String generator = cacheValue(text, "CMAKE_GENERATOR");
        String make = cacheValue(text, "CMAKE_MAKE_PROGRAM");
        String directory = cacheValue(text, "CMAKE_CACHEFILE_DIR");
        try {
            if (!"Ninja".equals(generator) || !Path.of(make).isAbsolute()
                    || !Path.of(directory).isAbsolute()
                    || !Files.isSameFile(Path.of(make), ninja)
                    || !Files.isSameFile(Path.of(directory), build))
                throw new IOException("CMake cache does not match the selected Ninja image.");
        } catch (java.nio.file.InvalidPathException invalid) {
            throw new IOException("Invalid CMake cache identity.", invalid);
        }
        var result = new LinkedHashMap<String, String>();
        result.put("CMakeCache.txt", HexFormat.of().formatHex(digest().digest(bytes)));
        for (String file : List.of("build.ninja", "zephyr/.config", "zephyr/zephyr.elf"))
            result.put(file, hash(build.resolve(file), cancelled));
        result.put("selected-ninja", hash(ninja, cancelled));
        return Map.copyOf(result);
    }

    private static String cacheValue(String text, String key) throws IOException {
        String found = null;
        for (String line : text.split("\\R")) {
            if (!line.startsWith(key + ":")) continue;
            int equals = line.indexOf('=');
            if (found != null || equals < 0 || equals == line.length() - 1)
                throw new IOException("Invalid or duplicate CMake cache identity.");
            found = line.substring(equals + 1);
        }
        if (found == null) throw new IOException("Missing CMake cache identity: " + key);
        return found;
    }

    private static void regular(Path path) throws IOException {
        if (Files.isSymbolicLink(path) || !Files.isRegularFile(path))
            throw new IOException("Required local build evidence is absent or not a regular file.");
    }

    private static String hash(Path path, BooleanSupplier cancelled) throws IOException {
        regular(path);
        var digest = digest();
        long total = 0;
        try (var stream = Files.newInputStream(path)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = stream.read(buffer)) != -1;) {
                checkCancelled(cancelled);
                total += n;
                if (total > FILE_LIMIT) throw new IOException("Build evidence exceeds size limit.");
                digest.update(buffer, 0, n);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
