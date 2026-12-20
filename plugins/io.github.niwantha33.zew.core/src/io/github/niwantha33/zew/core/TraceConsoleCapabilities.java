// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;
import java.util.Map;

/**
 * Read-only evidence from the effective, generated Zephyr .config.
 * A configured firmware backend does not prove probe support, wiring,
 * flash identity, or that the target is currently emitting data.
 */
public final class TraceConsoleCapabilities {
    private TraceConsoleCapabilities() {}

    public enum Backend { RAM_CTF, ITM_SWO, RTT, UART_USB, SEMIHOST }
    public enum State { CONFIGURED, NOT_CONFIGURED, UNSUPPORTED, UNKNOWN }

    public record Channel(Backend backend, String title, State state,
                          String explanation, String nextStep) {}
    public record Snapshot(List<Channel> channels, boolean buildConfigPresent) {
        public Snapshot { channels = List.copyOf(channels); }
        public Channel get(Backend backend) {
            return channels.stream().filter(item -> item.backend() == backend).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Missing trace backend: " + backend));
        }
    }

    public static Snapshot inspect(Map<String, String> effectiveConfig) {
        if (effectiveConfig == null || effectiveConfig.isEmpty()) {
            return new Snapshot(List.of(
                    unknown(Backend.RAM_CTF, "RAM / CTF"),
                    unknown(Backend.ITM_SWO, "ITM / SWO"),
                    unknown(Backend.RTT, "SEGGER RTT"),
                    unknown(Backend.UART_USB, "UART / USB serial"),
                    unknown(Backend.SEMIHOST, "Semihosting")), false);
        }
        Map<String, String> cfg = Map.copyOf(effectiveConfig);
        boolean ram = enabled(cfg, "CONFIG_TRACING", "CONFIG_TRACING_CTF",
                "CONFIG_TRACING_BACKEND_RAM");
        boolean rtt = any(cfg, "CONFIG_LOG_BACKEND_RTT", "CONFIG_RTT_CONSOLE",
                "CONFIG_SHELL_BACKEND_RTT");
        boolean uart = any(cfg, "CONFIG_UART_CONSOLE", "CONFIG_LOG_BACKEND_UART",
                "CONFIG_SHELL_BACKEND_SERIAL");
        boolean semihost = any(cfg, "CONFIG_SEMIHOST_CONSOLE", "CONFIG_LOG_BACKEND_SEMIHOST");
        return new Snapshot(List.of(
                new Channel(Backend.RAM_CTF, "RAM / CTF",
                        ram ? State.CONFIGURED : State.NOT_CONFIGURED,
                        ram ? "CTF event tracing to RAM is enabled in this build (binary data, not text)."
                                : "This build does not enable the complete CTF-to-RAM tracing path.",
                        "Requires CONFIG_TRACING=y, CONFIG_TRACING_CTF=y and "
                                + "CONFIG_TRACING_BACKEND_RAM=y; capture requires matching flashed firmware."),
                inspectSwo(cfg),
                new Channel(Backend.RTT, "SEGGER RTT", rtt ? State.CONFIGURED : State.NOT_CONFIGURED,
                        rtt ? "Firmware requests an RTT output backend; probe access is unverified."
                                : "No RTT console, log or shell backend enabled in this build.",
                        "Requires the selected Zephyr RTT backend, a compatible running debug probe "
                                + "and an explicitly configured RTT receiver."),
                new Channel(Backend.UART_USB, "UART / USB serial",
                        uart ? State.CONFIGURED : State.NOT_CONFIGURED,
                        uart ? "Firmware requests serial text output; port ownership and wiring are unverified."
                                : "No UART console, logging or shell backend enabled in this build.",
                        "Use an explicitly selected free serial port and matching baud rate. "
                                + "USB CDC ACM needs a firmware-backed serial console."),
                new Channel(Backend.SEMIHOST, "Semihosting",
                        semihost ? State.CONFIGURED : State.NOT_CONFIGURED,
                        semihost ? "Firmware requests debugger-hosted text; probe session is unverified."
                                : "No semihosting console/logging backend enabled in this build.",
                        "Use a debugger/runner that supports semihosting; it may pause the target.")), true);
    }

    /**
     * Offline preflight for the pinned Zephyr 4.4 SWO logging backend.
     * HAS_SWO is build evidence, not a measurement of physical silicon.
     * Never turn a generic Cortex-M name into a qualified MCU/probe pair.
     */
    private static Channel inspectSwo(Map<String, String> cfg) {
        String next = "Capture remains unavailable until the exact MCU, probe, SWO pin, "
                + "clock, encoding and stimulus port are physically qualified.";
        boolean armv6 = any(cfg, "CONFIG_CPU_CORTEX_M0", "CONFIG_CPU_CORTEX_M0PLUS",
                "CONFIG_CPU_CORTEX_M0_PLUS", "CONFIG_CPU_CORTEX_M1", "CONFIG_ARMV6_M");
        boolean nonArm = any(cfg, "CONFIG_XTENSA", "CONFIG_RISCV", "CONFIG_X86");
        if (armv6 || nonArm)
            return new Channel(Backend.ITM_SWO, "ITM / SWO", State.UNSUPPORTED,
                    "Selected architecture does not provide the supported Arm ITM/SWO logging path.", next);
        if (!any(cfg, "CONFIG_LOG_BACKEND_SWO", "CONFIG_SWO_CONSOLE", "CONFIG_ITM_CONSOLE"))
            return new Channel(Backend.ITM_SWO, "ITM / SWO", State.NOT_CONFIGURED,
                    "No ITM/SWO console or logging backend enabled in this build.", next);

        // This initial candidate scope is deliberately limited to known
        // Cortex-M3/M4/M7 configurations. Other cores remain unqualified.
        long candidates = List.of("CONFIG_CPU_CORTEX_M3", "CONFIG_CPU_CORTEX_M4",
                "CONFIG_CPU_CORTEX_M7").stream().filter(key -> "y".equals(cfg.get(key))).count();
        if (candidates != 1 || !enabled(cfg, "CONFIG_HAS_SWO", "CONFIG_LOG_BACKEND_SWO"))
            return new Channel(Backend.ITM_SWO, "ITM / SWO", State.UNKNOWN,
                    "SWO requested, but Cortex-M3/M4/M7 and Zephyr HAS_SWO/logging evidence "
                            + "are missing or ambiguous. Other cores/backends are unqualified.", next);

        int reference = swoFrequency(cfg.get("CONFIG_LOG_BACKEND_SWO_REF_FREQ_HZ"));
        int requested = swoFrequency(cfg.get("CONFIG_LOG_BACKEND_SWO_FREQ_HZ"));
        boolean nrz = "y".equals(cfg.get("CONFIG_LOG_BACKEND_SWO_PROTOCOL_NRZ"));
        boolean manchester = "y".equals(cfg.get("CONFIG_LOG_BACKEND_SWO_PROTOCOL_MANCHESTER"));
        if (reference <= 0 || requested < 0 || requested > reference || nrz == manchester)
            return new Channel(Backend.ITM_SWO, "ITM / SWO", State.UNKNOWN,
                    "SWO requested, but reference/output frequency or encoding evidence "
                            + "is missing, invalid or ambiguous.", next);
        // Zephyr uses the nearest integer divider (1 when requested is zero).
        // Use long arithmetic to avoid overflow, but do not claim a measured clock.
        long divider = requested == 0 ? 1 : ((long) reference + requested / 2L) / requested;
        if (divider < 1 || divider > 0xffffL)
            return new Channel(Backend.ITM_SWO, "ITM / SWO", State.UNKNOWN,
                    "SWO requested clock is outside the pinned backend's divider limit.", next);
        return new Channel(Backend.ITM_SWO, "ITM / SWO", State.CONFIGURED,
                "SWO logging build intent: reference " + reference + " Hz; requested output "
                        + (requested == 0 ? "maximum (0)" : requested + " Hz")
                        + "; encoding " + (nrz ? "NRZ" : "Manchester")
                        + "; stimulus port 0. Actual MCU, probe, pin and clock are unverified.", next);
    }

    private static int swoFrequency(String value) {
        if (value == null || !value.matches("[0-9]{1,10}")) return -1;
        try { return Integer.parseInt(value); }
        catch (NumberFormatException invalid) { return -1; }
    }

    private static Channel unknown(Backend backend, String title) {
        return new Channel(backend, title, State.UNKNOWN,
                "No generated zephyr/.config has been inspected.",
                "Select a built Zephyr project and refresh. No target access is performed.");
    }

    private static boolean any(Map<String, String> cfg, String... keys) {
        for (String key : keys) if ("y".equals(cfg.get(key))) return true;
        return false;
    }

    private static boolean enabled(Map<String, String> cfg, String... keys) {
        for (String key : keys) if (!"y".equals(cfg.get(key))) return false;
        return true;
    }
}
