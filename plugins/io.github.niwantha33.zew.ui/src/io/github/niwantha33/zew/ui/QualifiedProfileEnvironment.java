// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import org.eclipse.core.runtime.IProgressMonitor;
import io.github.niwantha33.zew.core.OfflineSetupRoot;
import io.github.niwantha33.zew.core.ProcessRunner;
import io.github.niwantha33.zew.core.ProjectEnvironmentSelection;

/** Selectable, narrowly compile-qualified environment; no implicit global selection. */
final class QualifiedProfileEnvironment {
    static final String PROFILE = ProjectEnvironmentSelection.PROFILE;
    static final String RELEASE = ProjectEnvironmentSelection.RELEASE;
    static final String BOARD = ProjectEnvironmentSelection.QUALIFIED_STARTER_BOARD;
    private static final String PREFIX = ".zew-python-profile-";
    private static final long MAX_RECORD = 1024 * 1024;
    private QualifiedProfileEnvironment() {}

    static boolean selected(Properties values) {
        return !values.getProperty(PROFILE, "").isBlank();
    }

    static void requireBoard(Properties values, String board) throws IOException {
        if (!ProjectEnvironmentSelection.supportsBoard(values, board))
            throw new IOException("This registered release is compile-qualified only for " + BOARD
                    + ". Select a separately qualified environment for other boards.");
    }

    private static Path plain(Path path, boolean directory) throws IOException {
        if (!path.isAbsolute() || !path.normalize().equals(path)
                || !(directory ? Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                               : Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                || !path.equals(path.toRealPath()))
            throw new IOException("Missing or redirected qualified profile member: " + path);
        return path;
    }

    private static String text(Path path, long limit) throws IOException {
        plain(path, false);
        if (Files.size(path) > limit) throw new IOException("Oversized profile record: " + path);
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private static Map<String, String> fields(String json) throws IOException {
        var result = new LinkedHashMap<String, String>();
        for (var row : MemoryProfilerJson.parseFields(json))
            if (result.putIfAbsent(row.field(), row.rawValue()) != null)
                throw new IOException("Duplicate profile field: " + row.field());
        return result;
    }

    private static String string(Map<String, String> fields, String key) throws IOException {
        String value = fields.get(key);
        if (value == null || !value.startsWith("\""))
            throw new IOException("Missing profile string: " + key);
        return MemoryProfilerJson.unquote(value);
    }

    private static void require(Map<String, String> fields, String key, String expected) throws IOException {
        if (!expected.equals(string(fields, key))) throw new IOException("Profile field mismatch: " + key);
    }

    private static String hash(Path path, long limit) throws Exception {
        plain(path, false);
        long size = Files.size(path);
        if (size > limit) throw new IOException("Profile evidence exceeds limit: " + path);
        var digest = MessageDigest.getInstance("SHA-256");
        long count = 0;
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = new byte[65536];
            for (int n; (n = stream.read(data)) != -1;) {
                count += n;
                if (count > size) throw new IOException("Profile evidence changed: " + path);
                digest.update(data, 0, n);
            }
        }
        if (count != size) throw new IOException("Profile evidence changed: " + path);
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Read-only structural registration check; full content verification occurs before builds. */
    static Properties load(Path root) throws Exception {
        root = plain(root.toAbsolutePath().normalize(), true);
        if (!Files.isRegularFile(root.resolve(".zew-managed"), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Selected folder has no managed installation record: " + root
                    + ". Select the installation root, not its workspace or SDK subfolder.");
        String marker = text(root.resolve(".zew-managed"), 128);
        String prefix = "source-only-win-x64-v1:";
        if (!marker.startsWith(prefix) || !marker.endsWith("\n"))
            throw new IOException("No registered alternate Zephyr environment.");
        String release = marker.substring(prefix.length(), marker.length() - 1);
        if (!ParallelSourceSetupHandler.stableRelease(release)
                || Files.exists(root.resolve(".zew-ready"), LinkOption.NOFOLLOW_LINKS)
                || Files.exists(root.resolve("environment.properties"), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Conflicting alternate environment metadata.");
        Path stage = null;
        try (var entries = Files.newDirectoryStream(root, PREFIX + "*")) {
            int count = 0;
            for (Path entry : entries) {
                if (++count > 200) throw new IOException("Too many release profiles.");
                if (!Files.exists(entry.resolve("registration.json"), LinkOption.NOFOLLOW_LINKS)) continue;
                plain(entry, true);
                if (stage != null) throw new IOException("Multiple registered profiles; review offline recovery.");
                stage = entry;
            }
        }
        if (stage == null) {
            String sourceState = Files.isRegularFile(root.resolve("workspace/.zew-source-ready"), LinkOption.NOFOLLOW_LINKS)
                    ? "Source installation recorded; no registered build profile." : "Source installation incomplete; no registered build profile.";
            throw new IOException(release + ": " + sourceState + " In Version Manager select this exact root, "
                    + "review/download required artifacts, review exact profile, prepare and qualify all, "
                    + "then Register qualified x86 profile. Existing installations remain unchanged.");
        }
        String profile = stage.getFileName().toString().substring(PREFIX.length());
        if (!VersionManagerHandler.validDigest(profile)) throw new IOException("Invalid registered profile path.");
        var registration = fields(text(stage.resolve("registration.json"), MAX_RECORD));
        if (!"1".equals(registration.get("schema")) || !"true".equals(registration.get("firmware_built"))
                || !"true".equals(registration.get("explicit_project_selection")))
            throw new IOException("Unsupported qualification registration.");
        require(registration, "kind", "qualified-starter-registration");
        require(registration, "status", "PROFILE_REGISTERED");
        require(registration, "profile_sha256", profile);
        require(registration, "release", release);
        require(registration, "board", BOARD);
        if (!root.equals(Path.of(string(registration, "root"))))
            throw new IOException("Registration belongs to a different installation path.");

        Path workspace = plain(root.resolve("workspace"), true);
        Path attempt = plain(stage.resolve("build-qualification"), true);
        Path receipt = attempt.resolve("receipt.json");
        require(registration, "compile_receipt_sha256", hash(receipt, MAX_RECORD));
        require(registration, "source_lock_sha256", hash(workspace.resolve(".zew/source-lock.json"), 16 * MAX_RECORD));
        var evidence = fields(text(receipt, MAX_RECORD));
        require(evidence, "kind", "release-compile-qualification");
        require(evidence, "status", "STARTER_FIRMWARE_BUILT");
        require(evidence, "profile_sha256", profile);
        require(evidence, "release", release);
        require(evidence, "board", BOARD);
        require(evidence, "firmware.sha256", string(registration, "firmware_sha256"));
        if (!"true".equals(evidence.get("firmware_built")))
            throw new IOException("No qualified firmware receipt.");

        String sdkVersion = text(stage.resolve("sdk/sdk_version"), 128).strip();
        String compilerPath;
        if ("1.0.1".equals(sdkVersion)) compilerPath = "sdk/gnu/x86_64-zephyr-elf/bin/x86_64-zephyr-elf-gcc.exe";
        else if (sdkVersion.matches("0\\.(16|17)\\.\\d+")) compilerPath = "sdk/x86_64-zephyr-elf/bin/x86_64-zephyr-elf-gcc.exe";
        else throw new IOException("Unsupported registered SDK layout: " + sdkVersion);
        var values = new Properties();
        Map<String, String> paths = Map.of("python", "runtime/python.exe",
                "cmake", "packages/cmake/data/bin/cmake.exe", "ninja", "packages/ninja/data/bin/ninja.exe",
                "compiler", compilerPath, "sdk", "sdk");
        for (var member : paths.entrySet()) {
            Path actual = plain(stage.resolve(member.getValue()), member.getKey().equals("sdk"));
            require(registration, "tool_paths." + member.getKey(),
                    root.relativize(actual).toString().replace('\\', '/'));
            values.setProperty(member.getKey().equals("python") ? "python" : "tools." + member.getKey(), actual.toString());
        }
        require(registration, "git", "git/cmd/git.exe");
        values.setProperty("tools.git", plain(root.resolve("git/cmd/git.exe"), false).toString());
        values.setProperty("workspace", workspace.toString());
        values.setProperty("board", BOARD);
        values.setProperty("zew.modules.none", "true");
        values.setProperty("zew.setupRoot", root.toString());
        values.setProperty(PROFILE, profile);
        values.setProperty(RELEASE, release);
        return values;
    }

    /** Existing project output is never reused for a different release profile. */
    static Path output(Path normal, Properties values) {
        if (!selected(values)) return normal;
        String profile = values.getProperty(PROFILE);
        if (!VersionManagerHandler.validDigest(profile)) throw new IllegalArgumentException("Invalid release profile");
        return normal.resolveSibling(normal.getFileName() + "-release-" + profile);
    }

    /** Reject a configured application which silently selects another profile's compiler or tools. */
    static void verifyBuildCache(Path build, Properties values, boolean required) throws IOException {
        if (!selected(values)) return;
        Path cache = build.resolve("CMakeCache.txt");
        if (!Files.exists(cache, LinkOption.NOFOLLOW_LINKS)) {
            if (required) throw new IOException("Qualified build is missing its CMake cache.");
            return;
        }
        String data = text(cache, 8 * MAX_RECORD);
        var keys = Map.of("CMAKE_C_COMPILER", "tools.compiler", "CMAKE_COMMAND", "tools.cmake",
                "CMAKE_MAKE_PROGRAM", "tools.ninja", "Python3_EXECUTABLE", "python",
                "_Python3_EXECUTABLE", "python");
        var observed = new java.util.HashSet<String>();
        for (String line : data.lines().toList()) {
            int colon = line.indexOf(':');
            if (colon < 1 || line.startsWith("//") || line.startsWith("#")) continue;
            String key = line.substring(0, colon);
            String property = keys.get(key);
            if (property == null) continue;
            int equals = line.indexOf('=', colon + 1);
            if (!observed.add(key) || equals < 0)
                throw new IOException("Invalid qualified CMake tool entry: " + key);
            Path actual = Path.of(line.substring(equals + 1));
            Path expected = Path.of(values.getProperty(property));
            if (!actual.isAbsolute() || !Files.isRegularFile(actual) || !Files.isSameFile(actual, expected))
                throw new IOException("Qualified CMake tool differs from the registered profile: " + key);
        }
        if (!observed.containsAll(List.of("CMAKE_C_COMPILER", "CMAKE_COMMAND", "CMAKE_MAKE_PROGRAM"))
                || (!observed.contains("Python3_EXECUTABLE") && !observed.contains("_Python3_EXECUTABLE")))
            throw new IOException("Incomplete qualified CMake tool selection; use a pristine build.");
    }

    /** Verify all exact source/tool/artifact receipts with the trusted bootstrap before build or clean. */
    static void verify(Properties values, IProgressMonitor monitor, Consumer<String> log) throws Exception {
        if (!selected(values)) return;
        Path root = Path.of(values.getProperty("zew.setupRoot"));
        Properties current = load(root);
        for (String key : List.of(PROFILE, RELEASE, "python", "workspace", "tools.sdk",
                "tools.cmake", "tools.ninja", "tools.git", "tools.compiler"))
            if (!current.getProperty(key).equals(values.getProperty(key)))
                throw new IOException("Registered profile changed: " + key);
        Path temp = Files.createTempDirectory("zew-verify-profile-");
        try {
            for (String helper : VersionManagerHandler.HELPERS) {
                try (var stream = Activator.getDefault().getBundle().getEntry("tools/" + helper).openStream()) {
                    Files.copy(stream, temp.resolve(helper));
                }
            }
            var command = List.of(plain(root.resolve("python/python.exe"), false).toString(),
                    "-I", "-B", "-X", "utf8", temp.resolve("version_manager.py").toString(),
                    "verify", "--root", root.toString(), "--release", values.getProperty(RELEASE),
                    "--git", values.getProperty("tools.git"), "--approve-profile", values.getProperty(PROFILE));
            var response = new ArrayList<String>();
            new ProcessRunner().run(command, temp, Duration.ofMinutes(20), monitor::isCanceled, line -> {
                if (line.startsWith("ZEW_PROFILE_RESULT\t")) {
                    if (response.size() < 2 && line.length() < MAX_RECORD)
                        response.add(line.substring("ZEW_PROFILE_RESULT\t".length()));
                } else log.accept(line);
            }, OfflineSetupRoot.bootstrapEnvironment(root, System.getenv())).requireSuccess();
            if (response.size() != 1) throw new IOException("Missing profile verification response.");
            var record = fields(response.getFirst());
            require(record, "status", "PROFILE_COMPILE_VERIFIED");
            require(record, "profile_sha256", values.getProperty(PROFILE));
            require(record, "release", values.getProperty(RELEASE));
            require(record, "board", BOARD);
            if (!"true".equals(record.get("firmware_built"))) throw new IOException("Compile receipt not verified.");
            log.accept("Registered release profile reverified: " + values.getProperty(RELEASE));
        } finally {
            try (var paths = Files.walk(temp)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList())
                    Files.deleteIfExists(path);
            }
        }
    }
}
