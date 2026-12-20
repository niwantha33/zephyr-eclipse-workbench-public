// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;
import java.nio.file.*;


public final class DemoConfigurationCompatibilityTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        System.out.println("PASS demo migration: " + message);
    }
    public static void main(String[] args) throws Exception {
        Path app = Files.createTempDirectory("legacy demo migration ");
        String original = Files.readString(Path.of("tests/fixtures/rtos_demo_legacy/prj.conf"));
        String cmake = Files.readString(Path.of("examples/rtos_analysis_demo/CMakeLists.txt"));
        try {
            Files.writeString(app.resolve("prj.conf"), original);
            Files.writeString(app.resolve("CMakeLists.txt"), cmake);
            check(!DemoConfigurationCompatibility.migrate(app, "another configure failure"), "no source changes without undefined-symbol diagnostic");
            Files.writeString(app.resolve("prj.conf"), original + "CONFIG_ASSERT=y\n");
            check(!DemoConfigurationCompatibility.migrate(app, "undefined symbol DEBUG_INFO"), "customized configuration is not rewritten");
            Files.writeString(app.resolve("prj.conf"), original);
            Files.writeString(app.resolve("CMakeLists.txt"), cmake.replace("rtos_analysis_demo", "other_application"));
            check(!DemoConfigurationCompatibility.migrate(app, "undefined symbol DEBUG_INFO"), "unrelated applications are not rewritten");
            Files.writeString(app.resolve("CMakeLists.txt"), cmake);
            // Windows Git checkouts may already contain CRLF. Normalize once.
            String windows = original.replace("\r\n", "\n").replace("\n", "\r\n");
            Files.writeString(app.resolve("prj.conf"), windows);
            check(DemoConfigurationCompatibility.migrate(app, "warning: attempt to assign 'y' to undefined symbol DEBUG_INFO"), "original Windows demo migrated after verified diagnostic");
            check(Files.readString(app.resolve(".zew/config-backup/prj.conf.before-debug-info-migration")).equals(windows), "exact original configuration backed up");
            check(!Files.readString(app.resolve("prj.conf")).contains("\r\nCONFIG_DEBUG_INFO=y"), "only obsolete assignment removed");
            check(Files.readString(app.resolve("prj.conf")).replace("# Zephyr emits debug information by default; select Debug (-Og) in Workbench.", "CONFIG_DEBUG_INFO=y").equals(windows), "other options and line endings preserved");
            check(!DemoConfigurationCompatibility.migrate(app, "undefined symbol DEBUG_INFO"), "migration is idempotent");

            Path config = app.resolve("prj.conf");
            Path saved = app.resolve(".zew/config-backup/prj.conf.before-debug-info-migration");
            String migrated = Files.readString(config);
            Files.writeString(config, windows);
            int[] attempts = {0};
            check(DemoConfigurationCompatibility.migrate(app, "undefined symbol DEBUG_INFO", (source, target) -> {
                if (++attempts[0] <= 2) throw new AccessDeniedException(target.toString());
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }) && attempts[0] == 3, "transient access denied retries and migrates");
            check(Files.readString(config).equals(migrated) && Files.readString(saved).equals(windows),
                    "retry preserves exact migrated content and backup");
            Files.writeString(config, windows);
            attempts[0] = 0;
            try {
                DemoConfigurationCompatibility.migrate(app, "undefined symbol DEBUG_INFO", (source, target) -> {
                    attempts[0]++;
                    throw new AccessDeniedException(target.toString());
                });
                throw new AssertionError("persistent access denied must fail");
            } catch (AccessDeniedException expected) {
                check(attempts[0] == 8 && Files.readString(config).equals(windows)
                        && Files.readString(saved).equals(windows), "persistent access denied fails boundedly without source loss");
            }
            String edited = windows + "CONFIG_ASSERT=y\n";
            attempts[0] = 0;
            try {
                DemoConfigurationCompatibility.migrate(app, "undefined symbol DEBUG_INFO", (source, target) -> {
                    attempts[0]++;
                    Files.writeString(target, edited);
                    throw new AccessDeniedException(target.toString());
                });
                throw new AssertionError("concurrent edit must stop retry");
            } catch (java.io.IOException expected) {
                check(expected.getMessage().contains("changed during migration") && attempts[0] == 1
                        && Files.readString(config).equals(edited) && Files.readString(saved).equals(windows),
                        "concurrent edit is not overwritten on retry");
            }
            try (var files = Files.list(app)) {
                check(files.noneMatch(path -> path.getFileName().toString().startsWith(".prj-compat-")),
                        "temporary files cleaned after retries and failures");
            }
        } finally {
            try (var files = Files.walk(app)) { for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(file); }
        }
    }
}
