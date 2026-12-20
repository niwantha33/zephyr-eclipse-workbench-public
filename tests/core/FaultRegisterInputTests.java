// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.FaultLogAnalysis;
import io.github.niwantha33.zew.core.FaultRegisterInput;

public class FaultRegisterInputTests {
    private static int checks;

    public static void main(String[] args) {
        var arch = FaultLogAnalysis.Architecture.ARMV7_M;
        var basic = FaultRegisterInput.parse(
                "PC=0x08000104 LR=0xFFFFFFF9 SP=0x20001000\nCFSR=0x00008200 HFSR=0x40000000 BFAR=0x2000FFFF\n");
        check(basic.usable(), "basic input usable");
        check(basic.provided().containsAll(java.util.List.of("PC", "LR", "SP", "CFSR", "HFSR", "BFAR")),
                "provided names");
        check(basic.missing().isEmpty(), "nothing missing");
        check(basic.rejected().isEmpty(), "nothing rejected");
        var report = FaultLogAnalysis.inspect(basic.normalizedLog(), arch);
        check(report.registers().get("PC").value() == 0x08000104L, "typed PC decoded by existing analysis");
        check(has(report, "PRECISERR"), "typed CFSR decoded");
        check(has(report, "BFAR is marked valid"), "typed BFAR validity");
        check(has(report, "EXC_RETURN 0xFFFFFFF9"), "LR token interpreted");
        check(has(report, "Thread mode using MSP"), "EXC_RETURN mode and stack");
        check(has(report, "basic stacked frame"), "EXC_RETURN frame type");

        var formats = FaultRegisterInput.parse("pc: 8000104\nr14=fffffffD, psp=20002000; exc_return=0xFFFFFFED\n# comment\n\n");
        check(formats.normalizedLog().contains("PC=0x08000104"), "bare hex and colon accepted");
        check(formats.normalizedLog().contains("LR=0xFFFFFFFD"), "r14 alias and mixed case");
        check(formats.normalizedLog().contains("EXC_RETURN=0xFFFFFFED"), "explicit EXC_RETURN");
        var psp = FaultLogAnalysis.inspect(formats.normalizedLog(), arch);
        check(has(psp, "Thread mode using PSP"), "PSP from EXC_RETURN bit");
        check(has(psp, "extended stacked frame"), "FP frame from EXC_RETURN bit");

        var handler = FaultLogAnalysis.inspect("EXC_RETURN=0xFFFFFFF1 PC=0x08000000", arch);
        check(has(handler, "Handler mode using MSP"), "handler mode token");
        var v6 = FaultLogAnalysis.inspect("LR=0xFFFFFFF9 PC=0x08000000",
                FaultLogAnalysis.Architecture.ARMV6_M);
        check(has(v6, "Thread mode using MSP") && !has(v6, "stacked frame,"),
                "ARMv6-M token without FP frame claim");
        var unspecified = FaultLogAnalysis.inspect("LR=0xFFFFFFF9 PC=0x08000000",
                FaultLogAnalysis.Architecture.UNSPECIFIED);
        check(!has(unspecified, "stacked frame belongs"), "no EXC_RETURN decode without architecture");
        var badToken = FaultLogAnalysis.inspect("EXC_RETURN=0x08000109 PC=0x08000000", arch);
        check(has(badToken, "does not look like an EXC_RETURN token"), "invalid token reported, not decoded");

        var rejected = FaultRegisterInput.parse(
                "PC=0x100000000\nFOO=0x1\nCFSR=0xZZZZ\nhello\nHFSR=\nSP=0x20001000\n");
        check(rejected.usable() && rejected.provided().equals(java.util.List.of("SP")),
                "only valid entries provided");
        check(rejected.rejected().size() == 5, "every bad entry reported");
        check(rejected.notes().contains("Not used, line 1"), "rejected line named");
        check(rejected.notes().contains("unknown register name"), "unknown name reason");
        check(rejected.missing().containsAll(java.util.List.of("PC", "CFSR", "HFSR")),
                "missing reported, not invented");
        check(!rejected.missing().contains("SP/MSP/PSP"), "SP present");

        var conflict = FaultRegisterInput.parse("PC=0x08000001\nPC=0x08000002\n");
        var conflictReport = FaultLogAnalysis.inspect(conflict.normalizedLog(), arch);
        check(!conflictReport.registers().containsKey("PC") && has(conflictReport, "conflicting values"),
                "conflicting typed values excluded like log values");

        var empty = FaultRegisterInput.parse("  \n# nothing\n");
        check(!empty.usable() && empty.missing().size() == 4, "empty input not usable");
        try { FaultRegisterInput.parse(null); throw new AssertionError("null rejected"); }
        catch (IllegalArgumentException expected) { checks++; }
        try { FaultRegisterInput.parse("x".repeat(FaultRegisterInput.MAX_INPUT_CHARS + 1));
              throw new AssertionError("size limit"); }
        catch (IllegalArgumentException expected) { checks++; }
        try { FaultRegisterInput.parse("PC=0x1\n".repeat(FaultRegisterInput.MAX_LINES + 1));
              throw new AssertionError("line limit"); }
        catch (IllegalArgumentException expected) { checks++; }
        System.out.println("FaultRegisterInputTests PASS (" + checks + " checks)");
    }

    private static boolean has(FaultLogAnalysis.Report report, String text) {
        return report.findings().stream().anyMatch(f -> f.message().contains(text));
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
