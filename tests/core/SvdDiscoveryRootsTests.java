// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.SvdDiscoveryRoots;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public final class SvdDiscoveryRootsTests {
    private static void check(boolean yes, String message) {
        if (!yes) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        var paths = List.of(Path.of("/workspace/modules/hal/stm32"),
                Path.of("/workspace/modules/hal/espressif"),
                Path.of("/workspace/modules/hal/nordic"),
                Path.of("/workspace/modules/hal/ti"));
        check(SvdDiscoveryRoots.prioritize("nrf5340dk/nrf5340/cpuapp", paths).get(0)
                .toString().endsWith("nordic"), "nRF HAL searched first");
        check(SvdDiscoveryRoots.prioritize("board/stm32f103xb", paths).get(0)
                .toString().endsWith("stm32"), "STM32 HAL searched first");
        check(SvdDiscoveryRoots.prioritize("board/esp32c3", paths).get(0)
                .toString().endsWith("espressif"), "Espressif HAL searched first");
        check(SvdDiscoveryRoots.prioritize("board/unknown_chip", paths).equals(paths),
                "unknown vendor preserves original ordering without guessing");
        check(SvdDiscoveryRoots.halFor("board/rp2040").equals("raspberrypi")
                && SvdDiscoveryRoots.halFor("board/samd21g18a").equals("atmel")
                && SvdDiscoveryRoots.halFor("board/ra6m3").equals("renesas")
                && SvdDiscoveryRoots.halFor("board/efr32mg24").equals("silabs"),
                "non-identity vendor HAL prefixes are supported");

        // Standard roots mirror the register view probe order: project
        // imports first, managed setup, user pack caches, environment
        // roots, vendor pack folders, West HAL modules, SDK last.
        Path project = Path.of("/proj");
        Path setup = Path.of("/setup");
        Path home = Path.of("/home/dev");
        Path workspace = Path.of("/ws");
        Path sdk = Path.of("/sdk");
        var roots = SvdDiscoveryRoots.standardRoots(project, setup, home, workspace, sdk,
                Map.of("CMSIS_PACK_ROOT", "/packs/a" + File.pathSeparator + "/packs/b",
                        "ZEW_VENDOR_SVD_DIRS", "  "),
                false);
        check(roots.get(0).equals(project.resolve(".zew/svd"))
                && roots.get(1).equals(project.resolve(".zew/vendor-svd")),
                "project-local SVD imports probed first");
        check(roots.indexOf(setup.resolve("vendor-svd")) < roots.indexOf(home.resolve(".zew/svd-cache")),
                "managed setup probed before user cache");
        check(roots.contains(Path.of("/packs/a")) && roots.contains(Path.of("/packs/b")),
                "environment pack roots split on the path separator");
        check(roots.contains(workspace.resolve("modules/hal/stm32"))
                && roots.contains(workspace.resolve("zephyr")),
                "West HAL modules and Zephyr tree are probed");
        check(roots.get(roots.size() - 1).equals(sdk), "SDK probed last on non-Windows");
        check(!roots.contains(Path.of("C:/ti")), "TI drive root only on Windows");
        check(SvdDiscoveryRoots.standardRoots(null, null, null, null, null, null, true)
                .equals(List.of(Path.of("C:/ti"))),
                "all-null inputs still yield the Windows TI root, never crash");
        check(SvdDiscoveryRoots.standardRoots(null, null, null, null, null, Map.of(), false)
                .isEmpty(),
                "all-null inputs on non-Windows yield no roots, never crash");
        System.out.println("SvdDiscoveryRootsTests PASS");
    }
}
