// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Opt-in real process qualification using the CI-selected Ninja and Python. */
public final class NativeReportExecutionProbe {
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Expected encoded Ninja, Python and build paths.");
        Path ninja = decode(args[0]);
        Path python = decode(args[1]);
        Path build = decode(args[2]);
        // CI invokes this with the existing selected managed environment.
        // Preserve only the explicit environment inputs needed by native reports.
        Map<String, String> env = new LinkedHashMap<>();
        for (String key : new String[] {"PATH", "ZEPHYR_BASE", "ZEPHYR_SDK_INSTALL_DIR",
                "ZEPHYR_TOOLCHAIN_VARIANT", "VIRTUAL_ENV", "PYTHONUTF8", "PYTHONIOENCODING"}) {
            String value = System.getenv(key);
            if (value != null && !value.isBlank()) env.put(key, value);
        }
        check(env.containsKey("PATH"), "Selected PATH missing");
        var runner = new NativeReportRunner();
        fixture(runner, ninja, python, env);
        for (var target : new NativeReportRunner.Target[] {
                NativeReportRunner.Target.RAM, NativeReportRunner.Target.ROM}) {
            var result = runner.run(build, ninja, target, env, true, () -> false);
            if (!result.state().equals("native-success"))
                System.err.println("Native " + target.nativeName() + " exit=" + result.exitCode()
                        + " output=" + result.untrustedOutput());
            check(result.state().equals("native-success") && result.exitCode() == 0
                    && !result.truncated() && result.before().equals(result.after())
                    && !result.untrustedOutput().isBlank(),
                    "Real build native report not established: " + target.nativeName() + " / " + result.state());
            System.out.println("PASS: real built image " + target.nativeName()
                    + " (unchanged selected artifact hashes)");
        }
        System.out.println("NativeReportExecutionProbe passed; no physical hardware tested.");
    }

    private static void fixture(NativeReportRunner runner, Path ninja, Path python,
            Map<String, String> env) throws Exception {
        Path root = Files.createTempDirectory("zew native probe ");
        try {
            Path image = Files.createDirectory(root.resolve("fixture image"));
            Path zephyr = Files.createDirectory(image.resolve("zephyr"));
            Files.writeString(zephyr.resolve(".config"), "CONFIG_TEST=y\n");
            Files.writeString(zephyr.resolve("zephyr.elf"), "synthetic");
            Files.writeString(image.resolve("CMakeCache.txt"),
                    "CMAKE_GENERATOR:INTERNAL=Ninja\nCMAKE_MAKE_PROGRAM:FILEPATH=" + ninja
                    + "\nCMAKE_CACHEFILE_DIR:INTERNAL=" + image.toRealPath() + "\n");
            // The only shell recipe in this disposable trusted fixture uses an
            // explicitly selected Python and a fixed local script.
            String interpreter = python.toRealPath().toString().replace('\\', '/');
            check(interpreter.chars().noneMatch(c -> c < 32 || "\"$%&|<>!^;".indexOf(c) >= 0),
                    "Unsafe fixture interpreter path");
            Files.writeString(image.resolve("delay.py"),
                    "import os, pathlib, time\n"
                    + "p = pathlib.Path('started.tmp')\n"
                    + "p.write_text(str(os.getpid()), encoding='ascii')\n"
                    + "p.replace('started')\n"
                    + "time.sleep(30)\n");
            Files.writeString(image.resolve("build.ninja"),
                    "rule delay\n  command = \"" + interpreter + "\" -I delay.py\n"
                    + "build ram_report: phony\nbuild traceconfig: delay\n");
            var success = runner.run(image, ninja, NativeReportRunner.Target.RAM,
                    env, true, () -> false);
            check(success.state().equals("native-success"), "Fixture native success");
            var missing = runner.run(image, ninja, NativeReportRunner.Target.ROM,
                    env, true, () -> false);
            check(missing.state().equals("failed") && missing.exitCode() != 0,
                    "Unsupported target must fail through real Ninja");

            Path started = image.resolve("started");
            long stop = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            boolean cancelled = false;
            try {
                runner.run(image, ninja, NativeReportRunner.Target.KCONFIG_TRACE, env, true,
                        () -> Files.isRegularFile(started) || System.nanoTime() >= stop);
            } catch (InterruptedIOException expected) {
                cancelled = true;
            }
            check(cancelled && Files.isRegularFile(started),
                    "Cancellation must occur after fixture child starts");
            long pid = Long.parseLong(Files.readString(started).strip());
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (alive(pid) && System.nanoTime() < deadline) Thread.sleep(50);
            check(!alive(pid), "Owned fixture child remained after cancellation");
            var retry = runner.run(image, ninja, NativeReportRunner.Target.RAM,
                    env, true, () -> false);
            check(retry.state().equals("native-success"), "Native retry after cancellation");
            System.out.println("PASS: real Ninja synthetic success, unsupported target, running child cancellation and retry");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList())
                    Files.deleteIfExists(path);
            }
        }
    }

    private static boolean alive(long pid) {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    private static Path decode(String value) {
        return Path.of(new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8));
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
