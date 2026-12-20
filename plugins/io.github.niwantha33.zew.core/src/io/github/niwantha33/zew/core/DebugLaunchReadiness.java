// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One pre-launch readiness verdict for a native debug session, the same for
 * every vendor board. Reuses the existing runner, probe-tool, GDB and SVD
 * validators instead of duplicating them, and reports every missing piece
 * at once in plain language — so a developer fixes the setup before the
 * debug server starts, instead of discovering one cryptic GDB error per
 * launch attempt.
 *
 * <p>A missing register map is a warning, never a blocker: core debugging
 * works without an SVD; only the peripheral register view is lost.
 * Nothing here touches hardware, the network, or a target process.</p>
 */
public final class DebugLaunchReadiness {
    private DebugLaunchReadiness() {}

    public enum Component { RUNNER, PROBE_TOOL, GDB, ELF, PORTS, REGISTERS }
    public enum Severity { BLOCKER, WARNING }

    public record Issue(Severity severity, Component component, String problem, String fix) {
        public Issue {
            Objects.requireNonNull(severity);
            Objects.requireNonNull(component);
            Objects.requireNonNull(problem);
            Objects.requireNonNull(fix);
        }
    }

    /** Vendor tool selections. Every field may be null when not selected. */
    public record Tools(String jlinkServer, String pyocdExecutable, Path setupRoot, Path python,
                        Path home, Path idfToolsPath) {
        public static Tools none() {
            return new Tools(null, null, null, null, null, null);
        }
    }

    public record Report(String board, String runner, List<Issue> issues) {
        public Report {
            issues = List.copyOf(issues);
        }
        public boolean ready() {
            return issues.stream().noneMatch(issue -> issue.severity() == Severity.BLOCKER);
        }
        public List<Issue> blockers() {
            return issues.stream().filter(issue -> issue.severity() == Severity.BLOCKER).toList();
        }
        public List<Issue> warnings() {
            return issues.stream().filter(issue -> issue.severity() == Severity.WARNING).toList();
        }
        /** Plain-language verdict a developer can act on without reading GDB output. */
        public String summary() {
            String target = board == null || board.isBlank() ? "this board" : board;
            var text = new StringBuilder();
            if (ready() && warnings().isEmpty())
                return "Debug launch is ready for " + target + " with runner " + runner
                        + ". GDB, ELF, ports and probe tool are verified; the register map is available.";
            if (ready()) text.append("Debug launch can start for ").append(target)
                    .append(" with runner ").append(runner)
                    .append(", but the register view needs attention:");
            else text.append("Debug launch is not ready for ").append(target)
                    .append(": fix ").append(blockers().size())
                    .append(blockers().size() == 1 ? " problem" : " problems").append(" first:");
            for (Issue issue : issues) {
                text.append("\n- ").append(issue.component()).append(": ").append(issue.problem())
                        .append(" Fix: ").append(issue.fix());
            }
            return text.toString();
        }
    }

    /**
     * Check the whole debug session before anything is launched. Every
     * check is independent, so all problems are reported together; a
     * failure in one area never hides a failure in another.
     */
    public static Report check(String board, String runnersYaml, String requestedRunner,
                               String gdb, Path elf, int gdbPort, int tclPort, int telnetPort,
                               Tools tools, List<Path> svdRoots, Path svdCache) {
        var issues = new ArrayList<Issue>();
        Tools selected = tools == null ? Tools.none() : tools;
        String yaml = runnersYaml == null ? "" : runnersYaml;

        String runner = null;
        try {
            runner = DebugBackend.select(yaml, requestedRunner);
        } catch (IOException error) {
            issues.add(new Issue(Severity.BLOCKER, Component.RUNNER, error.getMessage(),
                    "Declare a supported runner (openocd, jlink or pyocd) in the build's "
                    + "runners.yaml, or select one in the launch configuration."));
        }

        if (runner != null) checkProbeTool(board, runner, selected, issues);
        checkGdb(gdb, issues);
        checkElf(elf, issues);
        checkPorts(gdbPort, tclPort, telnetPort, issues);
        checkRegisters(board, svdRoots, svdCache, issues);
        return new Report(board, runner, issues);
    }

    private static void checkProbeTool(String board, String runner, Tools tools,
                                       List<Issue> issues) {
        switch (runner) {
            case "openocd" -> {
                if (!EspressifOpenOcd.appliesTo(board)) return;
                // Espressif targets need the vendor OpenOCD; a generic
                // OpenOCD cannot drive the ESP32-S3 USB JTAG interface.
                if (EspressifOpenOcd.discover(tools.home(), tools.idfToolsPath()).isEmpty())
                    issues.add(new Issue(Severity.BLOCKER, Component.PROBE_TOOL,
                            "No complete Espressif OpenOCD installation was found for " + board + ".",
                            "Complete an ESP-IDF tools installation with OpenOCD selected. "
                            + "Installing the EIM GUI alone is insufficient. Expected under "
                            + "%USERPROFILE%\\.espressif\\tools\\openocd-esp32 or IDF_TOOLS_PATH."));
            }
            case "jlink" -> {
                try {
                    ManagedVendorDebugTools.jlink(tools.jlinkServer());
                } catch (IOException error) {
                    issues.add(new Issue(Severity.BLOCKER, Component.PROBE_TOOL, error.getMessage(),
                            "Select the J-Link GDB Server in Zephyr > Manage Shared Debug Tools."));
                }
            }
            case "pyocd" -> {
                try {
                    ManagedVendorDebugTools.pyocd(tools.pyocdExecutable(), tools.setupRoot(), tools.python());
                } catch (IOException error) {
                    issues.add(new Issue(Severity.BLOCKER, Component.PROBE_TOOL, error.getMessage(),
                            "Install pyOCD in the selected managed setup, or select a trusted "
                            + "pyOCD installation in Zephyr > Manage Shared Debug Tools."));
                }
            }
            default -> { /* DebugBackend.select already rejects any other runner. */ }
        }
    }

    private static void checkGdb(String gdb, List<Issue> issues) {
        if (gdb == null || gdb.isBlank()) {
            issues.add(new Issue(Severity.BLOCKER, Component.GDB,
                    "No GDB executable is configured for this debug launch.",
                    "Rebuild with the matching Zephyr SDK so runners.yaml declares "
                    + "an architecture-correct GDB."));
            return;
        }
        if (!Files.isRegularFile(Path.of(gdb)))
            issues.add(new Issue(Severity.BLOCKER, Component.GDB,
                    "Configured GDB executable is missing: " + gdb + ".",
                    "Install the matching Zephyr SDK debugger and rebuild."));
    }

    private static void checkElf(Path elf, List<Issue> issues) {
        if (elf == null || !Files.isRegularFile(elf))
            issues.add(new Issue(Severity.BLOCKER, Component.ELF,
                    "Matching ELF debug symbols are missing: " + elf + ".",
                    "Build the Debug configuration first; debugging needs the exact "
                    + "ELF that was flashed to the board."));
    }

    private static void checkPorts(int gdbPort, int tclPort, int telnetPort, List<Issue> issues) {
        try {
            new DebugPorts(gdbPort, tclPort, telnetPort);
        } catch (IllegalArgumentException error) {
            issues.add(new Issue(Severity.BLOCKER, Component.PORTS, error.getMessage(),
                    "Choose three different free ports for GDB, TCL and Telnet "
                    + "in the launch configuration."));
        }
    }

    private static void checkRegisters(String board, List<Path> svdRoots, Path svdCache,
                                       List<Issue> issues) {
        var result = SvdAutoDiscovery.resolve(board, svdRoots == null ? List.of() : svdRoots, svdCache);
        if (result.state() == SvdAutoDiscovery.State.MATCHED) return;
        issues.add(new Issue(Severity.WARNING, Component.REGISTERS, result.explanation(),
                "Install the official CMSIS Device Family Pack for this chip, or load "
                + "an exact device .svd via Load SVD. Core debugging still works; "
                + "only the peripheral register view is unavailable."));
    }
}
