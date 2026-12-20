// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.TraceConsoleCapabilities;
import io.github.niwantha33.zew.core.TraceConsoleCapabilities.Backend;
import io.github.niwantha33.zew.core.TraceConsoleCapabilities.State;
import java.util.Map;

public final class TraceConsoleCapabilitiesTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        var missing = TraceConsoleCapabilities.inspect(Map.of());
        check(!missing.buildConfigPresent(), "Unbuilt target must not be presented as disabled");
        for (var channel : missing.channels())
            check(channel.state() == State.UNKNOWN, "No fabricated backend detection");

        var ram = TraceConsoleCapabilities.inspect(Map.of(
                "CONFIG_TRACING", "y", "CONFIG_TRACING_CTF", "y",
                "CONFIG_TRACING_BACKEND_RAM", "y", "CONFIG_RAM_TRACING_BUFFER_SIZE", "4096"));
        check(ram.get(Backend.RAM_CTF).state() == State.CONFIGURED, "RAM CTF configured");
        check(ram.get(Backend.ITM_SWO).state() == State.NOT_CONFIGURED, "RAM CTF is not SWO");
        check(ram.get(Backend.RAM_CTF).explanation().contains("binary"), "Binary CTF not text");

        var partial = TraceConsoleCapabilities.inspect(Map.of(
                "CONFIG_TRACING", "y", "CONFIG_TRACING_CTF", "y"));
        check(partial.get(Backend.RAM_CTF).state() == State.NOT_CONFIGURED,
                "Missing RAM backend must not be considered ready");

        var m0 = TraceConsoleCapabilities.inspect(Map.of(
                "CONFIG_CPU_CORTEX_M0PLUS", "y", "CONFIG_LOG_BACKEND_SWO", "y"));
        check(m0.get(Backend.ITM_SWO).state() == State.UNSUPPORTED,
                "Cortex-M0+ cannot claim ITM/SWO even when requested in .config");

        var other = TraceConsoleCapabilities.inspect(Map.of(
                "CONFIG_CPU_CORTEX_M4", "y", "CONFIG_LOG_BACKEND_SWO", "y",
                "CONFIG_HAS_SWO", "y", "CONFIG_LOG_BACKEND_SWO_REF_FREQ_HZ", "84000000",
                "CONFIG_LOG_BACKEND_SWO_FREQ_HZ", "2000000",
                "CONFIG_LOG_BACKEND_SWO_PROTOCOL_NRZ", "y",
                "CONFIG_LOG_BACKEND_RTT", "y", "CONFIG_UART_CONSOLE", "y",
                "CONFIG_SEMIHOST_CONSOLE", "y"));
        check(other.get(Backend.ITM_SWO).state() == State.CONFIGURED, "SWO build intent");
        check(other.get(Backend.RTT).state() == State.CONFIGURED, "RTT build intent");
        check(other.get(Backend.UART_USB).state() == State.CONFIGURED, "UART build intent");
        check(other.get(Backend.SEMIHOST).state() == State.CONFIGURED, "Semihosting build intent");
        check(other.get(Backend.ITM_SWO).explanation().contains("unverified"),
                "Configured means build intent, never connected probe proof");
        check(other.channels().size() == 5, "All transports visible");
        check(other.get(Backend.ITM_SWO).explanation().contains("84000000 Hz")
                && other.get(Backend.ITM_SWO).explanation().contains("2000000 Hz")
                && other.get(Backend.ITM_SWO).explanation().contains("NRZ")
                && other.get(Backend.ITM_SWO).explanation().contains("stimulus port 0"),
                "Display generated clock and encoding evidence, not measured values");
        check(other.get(Backend.ITM_SWO).nextStep().contains("Capture remains unavailable"),
                "Build evidence cannot authorize capture");

        var candidate = new java.util.HashMap<>(Map.of(
                "CONFIG_CPU_CORTEX_M4", "y", "CONFIG_HAS_SWO", "y",
                "CONFIG_LOG_BACKEND_SWO", "y",
                "CONFIG_LOG_BACKEND_SWO_REF_FREQ_HZ", "84000000",
                "CONFIG_LOG_BACKEND_SWO_FREQ_HZ", "2000000",
                "CONFIG_LOG_BACKEND_SWO_PROTOCOL_NRZ", "y"));
        for (String key : java.util.List.copyOf(candidate.keySet())) {
            var missingKey = new java.util.HashMap<>(candidate);
            missingKey.remove(key);
            State expected = key.equals("CONFIG_LOG_BACKEND_SWO") ? State.NOT_CONFIGURED : State.UNKNOWN;
            check(TraceConsoleCapabilities.inspect(missingKey).get(Backend.ITM_SWO).state() == expected,
                    "Missing SWO prerequisite: " + key);
        }
        for (String invalid : java.util.List.of("-1", "x", "2147483648", "84000001", "1")) {
            var wrongClock = new java.util.HashMap<>(candidate);
            wrongClock.put("CONFIG_LOG_BACKEND_SWO_FREQ_HZ", invalid);
            check(TraceConsoleCapabilities.inspect(wrongClock).get(Backend.ITM_SWO).state() == State.UNKNOWN,
                    "Reject invalid or out-of-range SWO frequency " + invalid);
        }
        var maxClock = new java.util.HashMap<>(candidate);
        maxClock.put("CONFIG_LOG_BACKEND_SWO_FREQ_HZ", "0");
        check(TraceConsoleCapabilities.inspect(maxClock).get(Backend.ITM_SWO).explanation()
                .contains("maximum (0)"), "Zero means maximum, not an observed zero clock");
        var wrongRef = new java.util.HashMap<>(candidate);
        wrongRef.put("CONFIG_LOG_BACKEND_SWO_REF_FREQ_HZ", "0");
        check(TraceConsoleCapabilities.inspect(wrongRef).get(Backend.ITM_SWO).state() == State.UNKNOWN,
                "Missing reference clock blocks preflight");
        var manchester = new java.util.HashMap<>(candidate);
        manchester.put("CONFIG_LOG_BACKEND_SWO_PROTOCOL_MANCHESTER", "y");
        check(TraceConsoleCapabilities.inspect(manchester).get(Backend.ITM_SWO).state() == State.UNKNOWN,
                "Conflicting protocols rejected");
        manchester.remove("CONFIG_LOG_BACKEND_SWO_PROTOCOL_NRZ");
        check(TraceConsoleCapabilities.inspect(manchester).get(Backend.ITM_SWO).explanation()
                .contains("Manchester"), "Manchester build intent only");
        for (String unsupported : java.util.List.of("CONFIG_CPU_CORTEX_M1", "CONFIG_XTENSA", "CONFIG_RISCV")) {
            var invalid = new java.util.HashMap<>(candidate);
            invalid.remove("CONFIG_CPU_CORTEX_M4");
            invalid.put(unsupported, "y");
            check(TraceConsoleCapabilities.inspect(invalid).get(Backend.ITM_SWO).state() == State.UNSUPPORTED,
                    "Unsupported architecture cannot authorize SWO: " + unsupported);
        }
        var otherCore = new java.util.HashMap<>(candidate);
        otherCore.remove("CONFIG_CPU_CORTEX_M4");
        otherCore.put("CONFIG_CPU_CORTEX_M33", "y");
        check(TraceConsoleCapabilities.inspect(otherCore).get(Backend.ITM_SWO).state() == State.UNKNOWN,
                "Unqualified core remains unknown");
        var ambiguous = new java.util.HashMap<>(candidate);
        ambiguous.put("CONFIG_CPU_CORTEX_M7", "y");
        check(TraceConsoleCapabilities.inspect(ambiguous).get(Backend.ITM_SWO).state() == State.UNKNOWN,
                "Ambiguous CPU selection rejected");
        System.out.println("TraceConsoleCapabilitiesTests PASS");
    }
}
