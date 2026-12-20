// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class NativeReportRunnerTests {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("native reports ");
        try {
            Path ninja = Files.writeString(root.resolve("ninja-test"), "synthetic");
            Path build = Files.createDirectory(root.resolve("image build"));
            Path zephyr = Files.createDirectory(build.resolve("zephyr"));
            Path config = Files.writeString(zephyr.resolve(".config"), "CONFIG_TEST=y");
            Files.writeString(zephyr.resolve("zephyr.elf"), "synthetic");
            Files.writeString(build.resolve("build.ninja"), "synthetic");
            Path cache = Files.writeString(build.resolve("CMakeCache.txt"),
                    "CMAKE_GENERATOR:INTERNAL=Ninja\nCMAKE_MAKE_PROGRAM:FILEPATH=" + ninja
                    + "\nCMAKE_CACHEFILE_DIR:INTERNAL=" + build + "\n");
            Map<String, String> env = Map.of("PATH", root.toString());
            var calls = new AtomicInteger();
            var runner = new NativeReportRunner((command, cwd, timeout, cancelled, selected) -> {
                calls.incrementAndGet();
                check(command.equals(List.of(ninja.toRealPath().toString(), "-C",
                        build.toRealPath().toString(), "ram_report")), "exact command");
                check(cwd.equals(build.toRealPath()), "selected image");
                check(selected instanceof ProcessEnvironment, "isolation policy");
                check(timeout.toSeconds() == 120, "bounded time");
                return new ProcessRunner.Result(0, "native synthetic report", false);
            });
            var target = NativeReportRunner.Target.RAM;
            rejects(() -> runner.run(build, ninja, target, env, false, () -> false));
            rejects(() -> runner.run(build, ninja, target, env, true, () -> true));
            rejects(() -> runner.run(build, ninja, target, Map.of(), true, () -> false));
            rejects(() -> runner.run(build, ninja, target,
                    Map.of("PATH", "one", "Path", "two"), true, () -> false));
            check(calls.get() == 0, "no unauthorized execution");
            var success = runner.run(build, ninja, target, env, true, () -> false);
            check(success.state().equals("native-success"), "success");
            check(success.before().equals(success.after()) && success.before().size() == 5,
                    "snapshot identity");
            var changed = new NativeReportRunner((c, d, t, x, e) -> {
                Files.writeString(config, "CONFIG_TEST=n");
                return new ProcessRunner.Result(0, "changed", false);
            }).run(build, ninja, target, env, true, () -> false);
            check(changed.state().equals("inputs-changed"), "stale evidence");
            var failed = new NativeReportRunner((c, d, t, x, e) ->
                    new ProcessRunner.Result(1, "failed", false))
                    .run(build, ninja, target, env, true, () -> false);
            check(failed.state().equals("failed"), "nonzero exit");
            var truncated = new NativeReportRunner((c, d, t, x, e) ->
                    new ProcessRunner.Result(0, "partial", true))
                    .run(build, ninja, target, env, true, () -> false);
            check(truncated.state().equals("truncated"), "truncated output");
            Files.writeString(cache, Files.readString(cache) + "CMAKE_GENERATOR:INTERNAL=Ninja\n");
            rejects(() -> runner.run(build, ninja, target, env, true, () -> false));
            check(calls.get() == 1, "invalid cache refused");
        } finally {
            try (var files = Files.walk(root)) {
                for (Path path : files.sorted(java.util.Comparator.reverseOrder()).toList())
                    Files.deleteIfExists(path);
            }
        }
        System.out.println("NativeReportRunnerTests passed");
    }

    @FunctionalInterface interface Operation { void run() throws Exception; }
    private static void rejects(Operation operation) throws Exception {
        try { operation.run(); }
        catch (IOException expected) { return; }
        throw new AssertionError("Expected refusal");
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
