// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.FlashDebugBuild;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class FlashDebugBuildTests {
    private static int checks;
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); checks++; }
    private static void rejects(Action action, String message) throws Exception {
        try { action.run(); throw new AssertionError(message); }
        catch (IOException expected) { checks++; }
    }
    @FunctionalInterface private interface Action { void run() throws Exception; }
    private static void fixture(Path build) throws Exception {
        Path zephyr = Files.createDirectories(build.resolve("zephyr"));
        Files.write(zephyr.resolve("zephyr.elf"), new byte[] {0x7f, 'E', 'L', 'F', 1, 2, 3, 4});
        Files.writeString(zephyr.resolve("runners.yaml"), "config:\n  elf_file: zephyr.elf\nflash-runner: openocd\n");
        Files.writeString(zephyr.resolve(".config"), "CONFIG_DEBUG_THREAD_INFO=y\n");
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("zew-flash-debug Ω ");
        try {
            Path build = root.resolve("build");
            fixture(build);
            var identity = FlashDebugBuild.capture(build, "lp_mspm0g3507/mspm0g3507", "Debug");
            identity.verify(build, "lp_mspm0g3507/mspm0g3507", "Debug");
            checks++;
            var attributes = identity.attributes();
            FlashDebugBuild.verifyAttributes(attributes, build, "lp_mspm0g3507/mspm0g3507", "Debug");
            checks++;
            var tampered = new java.util.HashMap<>(attributes);
            tampered.put("elf", "/untrusted/external.elf");
            rejects(() -> FlashDebugBuild.verifyAttributes(tampered, build, "lp_mspm0g3507/mspm0g3507", "Debug"), "imported identities are compared, never followed as paths");
            check(identity.debugElf().equals(build.resolve("zephyr/zephyr.elf").toRealPath()), "snapshot uses runner ELF");
            identity.verify(build.resolve(".." ).resolve("build"), "lp_mspm0g3507/mspm0g3507", "Debug");
            checks++;
            rejects(() -> identity.verify(build, "different/board", "Debug"), "board change blocks Debug");
            rejects(() -> identity.verify(build, "lp_mspm0g3507/mspm0g3507", "Release"), "profile change blocks Debug");
            Path other = root.resolve("other"); fixture(other);
            rejects(() -> identity.verify(other, "lp_mspm0g3507/mspm0g3507", "Debug"), "identical bytes in different build cannot substitute");
            // Same-size binary mutation must be detected by content, not output timestamps or path alone.
            Path elf = build.resolve("zephyr/zephyr.elf");
            var stamp = Files.getLastModifiedTime(elf);
            Files.write(elf, new byte[] {0x7f, 'E', 'L', 'F', 4, 3, 2, 1});
            Files.setLastModifiedTime(elf, stamp);
            rejects(() -> identity.verify(build, "lp_mspm0g3507/mspm0g3507", "Debug"), "same-size rebuilt ELF blocks Debug");
            rejects(() -> FlashDebugBuild.verifyAttributes(attributes, build, "lp_mspm0g3507/mspm0g3507", "Debug"), "queued launch cannot use an ELF rebuilt after Flash");
            fixture(build);
            Files.writeString(build.resolve("zephyr/.config"), "CONFIG_DEBUG_THREAD_INFO=n\n");
            rejects(() -> identity.verify(build, "lp_mspm0g3507/mspm0g3507", "Debug"), "generated Kconfig change blocks Debug");
            fixture(build);
            Files.copy(elf, build.resolve("zephyr/other.elf"));
            Files.writeString(build.resolve("zephyr/runners.yaml"), "config:\n  elf_file: other.elf\nflash-runner: openocd\n");
            rejects(() -> identity.verify(build, "lp_mspm0g3507/mspm0g3507", "Debug"), "runner ELF selection change blocks Debug even with identical ELF bytes");
            fixture(build);
            Files.writeString(build.resolve("zephyr/runners.yaml"), "config:\n  elf_file: zephyr.elf\nflash-runner: jlink\n");
            rejects(() -> identity.verify(build, "lp_mspm0g3507/mspm0g3507", "Debug"), "runner change blocks Debug");
            fixture(build);
            Files.delete(elf);
            rejects(() -> identity.verify(build, "lp_mspm0g3507/mspm0g3507", "Debug"), "deleted ELF blocks Debug");
            fixture(build);
            Files.writeString(build.resolve("zephyr/.config"), "");
            rejects(() -> FlashDebugBuild.capture(build, "board", "Debug"), "empty configuration has no identity");
            fixture(build);
            Files.writeString(build.resolve("zephyr/runners.yaml"), " ".repeat(1024 * 1024 + 1));
            rejects(() -> FlashDebugBuild.capture(build, "board", "Debug"), "oversized metadata bounded");
            fixture(build);
            rejects(() -> FlashDebugBuild.capture(build, "", "Debug"), "missing board rejected");
            rejects(() -> FlashDebugBuild.capture(build, "board", "Debug\n"), "invalid profile rejected");
            Path external = root.resolve("external.config");
            Files.writeString(external, "CONFIG_DEBUG_THREAD_INFO=y\n");
            try {
                Files.delete(build.resolve("zephyr/.config"));
                Files.createSymbolicLink(build.resolve("zephyr/.config"), external);
                rejects(() -> FlashDebugBuild.capture(build, "board", "Debug"), "external config symlink rejected");
            } catch (UnsupportedOperationException | java.nio.file.FileSystemException unavailable) {
                System.out.println("SKIP config symlink fixture: " + unavailable.getMessage());
            }
            // Separate fixture: the debug ELF remains unchanged while a
            // configured programming image or signing byproduct changes.
            Path imageBuild = root.resolve("images");
            fixture(imageBuild);
            Path imageDir = imageBuild.resolve("zephyr");
            Files.writeString(imageDir.resolve(".config"),
                    "CONFIG_BUILD_OUTPUT_BIN=y\nCONFIG_BUILD_OUTPUT_HEX=y\n");
            Files.write(imageDir.resolve("zephyr.bin"), new byte[] {1, 2, 3, 4});
            Files.writeString(imageDir.resolve("zephyr.hex"), ":00000001FF\n");
            Files.write(imageDir.resolve("zephyr.signed.bin"), new byte[] {5, 6, 7, 8});
            Files.writeString(imageBuild.resolve("CMakeCache.txt"),
                    "BYPRODUCT_KERNEL_SIGNED_BIN_NAME:FILEPATH=zephyr/zephyr.signed.bin\n");
            var images = FlashDebugBuild.capture(imageBuild, "board", "Debug");
            var imageAttributes = images.attributes();
            for (String name : java.util.List.of("zephyr.bin", "zephyr.hex", "zephyr.signed.bin")) {
                String key = "output-sha256:zephyr/" + name;
                check(imageAttributes.getOrDefault(key, "").matches("[0-9a-f]{64}"),
                        "mandatory image hash captured: " + name);
                Path image = imageDir.resolve(name);
                byte[] original = Files.readAllBytes(image);
                var originalTime = Files.getLastModifiedTime(image);
                byte[] changed = original.clone();
                changed[0] ^= 1;
                Files.write(image, changed);
                Files.setLastModifiedTime(image, originalTime);
                rejects(() -> images.verify(imageBuild, "board", "Debug"),
                        "same-size image change must block Debug: " + name);
                rejects(() -> FlashDebugBuild.verifyAttributes(imageAttributes, imageBuild, "board", "Debug"),
                        "queued launch must reject changed image: " + name);
                Files.write(image, original);
                images.verify(imageBuild, "board", "Debug");
                checks++;
            }
            Files.delete(imageDir.resolve("zephyr.bin"));
            rejects(() -> images.verify(imageBuild, "board", "Debug"), "missing programming output blocks Debug");
            Files.write(imageDir.resolve("zephyr.bin"), new byte[] {1, 2, 3, 4});
            Files.writeString(imageBuild.resolve("CMakeCache.txt"), "");
            rejects(() -> images.verify(imageBuild, "board", "Debug"), "changed mandatory byproduct set blocks Debug");
            var legacy = new java.util.HashMap<>(imageAttributes);
            legacy.keySet().removeIf(key -> key.startsWith("output-sha256:"));
            rejects(() -> FlashDebugBuild.verifyAttributes(legacy, imageBuild, "board", "Debug"),
                    "older identity without output hashes requires a new Flash and Debug");
            System.out.println("FlashDebugBuildTests PASS: " + checks + " checks");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path file : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }
}
