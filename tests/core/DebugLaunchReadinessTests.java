// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/** One pre-launch verdict per vendor; every missing piece reported together. No hardware used. */
public final class DebugLaunchReadinessTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }
    private static String yaml(String runner) {
        return "debug-runner: " + runner + "\nargs:\n  openocd:\n  jlink:\n  pyocd:\n";
    }
    private static String svd(String device) {
        return "<device><name>" + device + "</name><size>32</size><peripherals><peripheral>"
                + "<name>GPIOA</name><baseAddress>0x400A0000</baseAddress><registers>"
                + "<register><name>DOUT</name><addressOffset>0x4</addressOffset></register>"
                + "</registers></peripheral></peripherals></device>";
    }
    private static Path jlinkPair(Path root) throws IOException {
        Path vendor = Files.createDirectories(root.resolve("SEGGER"));
        Files.writeString(vendor.resolve("JLinkGDBServerCL.exe"), "fixture");
        Files.writeString(vendor.resolve("JLink.exe"), "fixture");
        return vendor.resolve("JLinkGDBServerCL.exe");
    }
    private static Path[] pyocdSetup(Path root) throws IOException {
        Path setup = Files.createDirectories(root.resolve("managed setup"));
        Path python = Files.writeString(
                Files.createDirectories(setup.resolve("python")).resolve("python.exe"), "fixture");
        Files.writeString(Files.createDirectories(python.getParent().resolve("Scripts"))
                .resolve("pyocd.exe"), "fixture");
        return new Path[] {setup, python};
    }
    private static void espressifTool(Path home, String version) throws IOException {
        Path product = home.resolve(".espressif/tools/openocd-esp32/" + version + "/openocd-esp32");
        Files.writeString(Files.createDirectories(product.resolve("bin")).resolve("openocd.exe"),
                "fake vendor debug tool");
        Path scripts = Files.createDirectories(product.resolve("share/openocd/scripts"));
        Files.createDirectories(scripts.resolve("interface"));
        Files.createDirectories(scripts.resolve("target"));
        Files.writeString(scripts.resolve("interface/esp_usb_jtag.cfg"), "interface test");
        Files.writeString(scripts.resolve("target/esp32s3.cfg"), "target test");
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("zew-debug-readiness-").toRealPath();
        try {
            Path gdb = Files.writeString(root.resolve("arm-none-eabi-gdb"), "fixture");
            Path elf = Files.writeString(root.resolve("zephyr.elf"), "fixture");
            Path svdRoot = Files.createDirectories(root.resolve("svd"));
            Files.writeString(svdRoot.resolve("MSPM0G3507.svd"), svd("MSPM0G3507"));
            Path cache = root.resolve("svd-cache");

            // TI board, J-Link, exact SVD: fully ready, no warnings.
            var jlink = jlinkPair(root);
            var ready = DebugLaunchReadiness.check("lp_mspm0g3507/mspm0g3507", yaml("jlink"), "",
                    gdb.toString(), elf, 3333, 6333, 4444,
                    new DebugLaunchReadiness.Tools(jlink.toString(), null, null, null, null, null),
                    List.of(svdRoot), cache);
            check(ready.ready() && ready.runner().equals("jlink") && ready.issues().isEmpty(),
                    "ready TI J-Link session with exact SVD");
            check(ready.summary().contains("Debug launch is ready for lp_mspm0g3507/mspm0g3507"),
                    "ready summary names board and runner");

            // Same session without any SVD root: ready, but registers warned, never blocked.
            var noSvd = DebugLaunchReadiness.check("lp_mspm0g3507/mspm0g3507", yaml("jlink"), "",
                    gdb.toString(), elf, 3333, 6333, 4444,
                    new DebugLaunchReadiness.Tools(jlink.toString(), null, null, null, null, null),
                    List.of(), cache);
            check(noSvd.ready() && noSvd.warnings().size() == 1
                    && noSvd.warnings().get(0).component() == DebugLaunchReadiness.Component.REGISTERS,
                    "missing SVD is a warning, not a blocker");
            check(noSvd.summary().contains("register view needs attention"),
                    "warning summary names the register view");

            // Everything missing at once: all four blockers reported together, not one at a time.
            var broken = DebugLaunchReadiness.check("nucleo_f446re/stm32f446xx", "", "",
                    null, root.resolve("missing.elf"), 3333, 3333, 4444,
                    DebugLaunchReadiness.Tools.none(), List.of(), cache);
            check(!broken.ready() && broken.blockers().size() == 4,
                    "runner, GDB, ELF and ports reported together: " + broken.blockers().size());
            check(broken.blockers().stream().map(DebugLaunchReadiness.Issue::component).toList()
                    .containsAll(List.of(DebugLaunchReadiness.Component.RUNNER,
                            DebugLaunchReadiness.Component.GDB, DebugLaunchReadiness.Component.ELF,
                            DebugLaunchReadiness.Component.PORTS)),
                    "each missing piece named by component");
            check(broken.summary().contains("not ready") && broken.summary().contains("Fix:"),
                    "blocked summary gives a fix for every problem");

            // Unknown runner names the runner instead of a generic failure.
            var bogus = DebugLaunchReadiness.check("nucleo_f446re/stm32f446xx",
                    "debug-runner: bogus\nargs:\n  openocd:\n", "", gdb.toString(), elf,
                    3333, 6333, 4444, DebugLaunchReadiness.Tools.none(), List.of(), cache);
            check(!bogus.ready() && bogus.blockers().size() == 1
                    && bogus.blockers().get(0).problem().contains("bogus"),
                    "unsupported runner rejected with its name");

            // J-Link selected but no server chosen: probe tool blocker, launch still checked.
            var noProbe = DebugLaunchReadiness.check("nucleo_f446re/stm32f446xx", yaml("jlink"), "",
                    gdb.toString(), elf, 3333, 6333, 4444,
                    DebugLaunchReadiness.Tools.none(), List.of(), cache);
            check(noProbe.blockers().stream().anyMatch(issue ->
                    issue.component() == DebugLaunchReadiness.Component.PROBE_TOOL),
                    "missing J-Link server named as probe tool problem");

            // pyOCD from a managed setup: ready on the same board shape.
            var pyocd = pyocdSetup(root);
            var py = DebugLaunchReadiness.check("nucleo_f446re/stm32f446xx", yaml("pyocd"), "",
                    gdb.toString(), elf, 3333, 6333, 4444,
                    new DebugLaunchReadiness.Tools(null, "", pyocd[0], pyocd[1], null, null),
                    List.of(), cache);
            check(py.ready() && py.runner().equals("pyocd"),
                    "managed pyOCD session ready");

            // ESP32-S3 without Espressif OpenOCD: blocked with the vendor-specific fix.
            var espMissing = DebugLaunchReadiness.check("esp32s3_devkitc/esp32s3/procpu",
                    yaml("openocd"), "", gdb.toString(), elf, 3333, 6333, 4444,
                    new DebugLaunchReadiness.Tools(null, null, null, null, root, null),
                    List.of(), cache);
            check(espMissing.blockers().stream().anyMatch(issue ->
                    issue.component() == DebugLaunchReadiness.Component.PROBE_TOOL
                    && issue.fix().contains("EIM GUI alone")),
                    "ESP32 without vendor OpenOCD blocked with install guidance");

            // Same ESP32 board with a complete Espressif OpenOCD installation: ready.
            espressifTool(root, "v0.12.0-esp32-20260831");
            var espReady = DebugLaunchReadiness.check("esp32s3_devkitc/esp32s3/procpu",
                    yaml("openocd"), "", gdb.toString(), elf, 3333, 6333, 4444,
                    new DebugLaunchReadiness.Tools(null, null, null, null, root, null),
                    List.of(), cache);
            check(espReady.ready() && espReady.runner().equals("openocd"),
                    "ESP32 with vendor OpenOCD ready");

            // Null inputs never crash the check; they are reported as missing pieces.
            var nulls = DebugLaunchReadiness.check(null, null, null, null, null,
                    3333, 6333, 4444, null, null, null);
            check(!nulls.ready(), "null inputs reported, not thrown");
            System.out.println("DebugLaunchReadinessTests PASS: " + checks + " checks");
        } finally {
            try (var paths = Files.walk(root)) {
                for (var item : paths.sorted(Comparator.reverseOrder()).toList())
                    Files.deleteIfExists(item);
            }
        }
    }
}
