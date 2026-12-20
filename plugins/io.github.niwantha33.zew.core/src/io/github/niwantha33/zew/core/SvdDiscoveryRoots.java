// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Search-order hints only; never evidence that an SVD belongs to a given chip. */
public final class SvdDiscoveryRoots {
    private SvdDiscoveryRoots() {}

    /**
     * The standard places exact-chip register definitions are probed, in
     * probe order: project-local imports first, then the managed setup,
     * user pack caches, environment-configured pack roots, vendor IDE pack
     * folders, West HAL modules and the SDK. Mirrors the register view's
     * list so a pre-launch readiness warning means the same thing the view
     * would find. Any argument may be null; malformed environment entries
     * are ignored. Roots are hints only — SvdAutoDiscovery still verifies
     * the exact device before anything is trusted.
     */
    public static List<Path> standardRoots(Path projectDir, Path setupRoot, Path userHome,
                                           Path workspace, Path sdk,
                                           Map<String, String> environment, boolean windows) {
        var roots = new ArrayList<Path>();
        if (projectDir != null) {
            roots.add(projectDir.resolve(".zew/svd"));
            roots.add(projectDir.resolve(".zew/vendor-svd"));
        }
        if (setupRoot != null) {
            roots.add(setupRoot.resolve("vendor-svd"));
            roots.add(setupRoot.resolve("svd"));
        }
        if (userHome != null) {
            // Older managed installs cached exact vendor SVDs here.
            roots.add(userHome.resolve(".zew/svd-cache"));
            roots.add(userHome.resolve(".cmsis/packs"));
            roots.add(userHome.resolve(".cmsis-packs"));
        }
        // Standard Arm CMSIS-Pack managers and vendor IDE installations.
        if (environment != null) {
            for (String variable : new String[] {
                    "CMSIS_PACK_ROOT", "CMSIS_PACK_PATH", "KEIL_PACK_ROOT",
                    "PACK_ROOT", "ZEW_VENDOR_SVD_DIRS" }) {
                String configured = environment.get(variable);
                if (configured == null || configured.isBlank()) continue;
                for (String item : configured.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                    if (!item.isBlank()) {
                        try { roots.add(Path.of(item)); }
                        catch (InvalidPathException ignored) { /* Ignore malformed root. */ }
                    }
                }
            }
        }
        if (userHome != null) {
            roots.add(userHome.resolve("AppData/Local/Arm/Packs"));
            roots.add(userHome.resolve("AppData/Local/Keil/Packs"));
            roots.add(userHome.resolve("AppData/Local/CMSIS/Packs"));
            roots.add(userHome.resolve(".cache/arm/packs"));
            roots.add(userHome.resolve("AppData/Local/Espressif"));
            roots.add(userHome.resolve("esp/esp-idf"));
        }
        if (workspace != null) {
            roots.add(workspace.resolve("modules/hal/espressif"));
            roots.add(workspace.resolve("modules/hal/stm32"));
            roots.add(workspace.resolve("modules/hal/nordic"));
            roots.add(workspace.resolve("modules/hal/ti"));
            roots.add(workspace.resolve("modules/hal/raspberrypi"));
            roots.add(workspace.resolve("modules/hal/atmel"));
            roots.add(workspace.resolve("modules/hal/renesas"));
            roots.add(workspace.resolve("modules/hal/silabs"));
            roots.add(workspace.resolve("modules/hal"));
            roots.add(workspace.resolve("zephyr"));
        }
        if (sdk != null) roots.add(sdk);
        if (windows) roots.add(Path.of("C:/ti"));
        return List.copyOf(roots);
    }
    public static String halFor(String target) {
        String part = SvdAutoDiscovery.partFromBoard(target);
        if (part.startsWith("stm32")) return "stm32";
        if (part.startsWith("nrf")) return "nordic";
        if (part.startsWith("esp32")) return "espressif";
        if (part.startsWith("rp2")) return "raspberrypi";
        if (part.startsWith("samd") || part.startsWith("same") || part.startsWith("samc"))
            return "atmel";
        if (part.startsWith("ra6") || part.startsWith("ra4") || part.startsWith("ra2"))
            return "renesas";
        if (part.startsWith("efr32")) return "silabs";
        if (part.startsWith("msp")) return "ti";
        return "";
    }
    public static List<Path> prioritize(String target, List<Path> roots) {
        if (roots == null) return List.of();
        String vendor = halFor(target);
        if (vendor.isEmpty()) return List.copyOf(roots);
        var ordered = new ArrayList<>(roots);
        // Keep every root in the input. The HAL folder name cannot validate a chip.
        ordered.sort(Comparator.comparingInt(path -> {
            if (path == null) return 2;
            String s = path.toString().replace('\\', '/').toLowerCase(Locale.ROOT);
            return s.endsWith("/modules/hal/" + vendor) ? 0 : 1;
        }));
        return List.copyOf(ordered);
    }
}
