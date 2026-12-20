// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeRuleConfigLoader;
import io.github.niwantha33.zew.core.CodeRuleEngine;
import java.util.List;

/**
 * Finding-to-marker mapping, scan output and config application. No
 * Eclipse runtime is used: the marker data is pure logic, and the
 * Eclipse side only publishes what this class describes.
 */
public final class CodeRuleMarkersTests {
    private static int checks;

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static final String BAD_SPI = "int spi_write_reg(uint8_t reg, uint8_t value) {\n"
            + "    uint8_t buf[2] = {reg, value};\n"
            + "    spi_transfer(buf, len);\n"
            + "    spi_init(3, 8000000);\n"
            + "    return 0;\n"
            + "}\n";

    private static final String GOOD_SPI = "#define SPI_TRANSFER_LEN 2\n"
            + "int spi_write_reg(uint8_t reg, uint8_t value) {\n"
            + "    uint8_t buf[SPI_TRANSFER_LEN] = {reg, value};\n"
            + "    if (spi_transfer(buf, SPI_TRANSFER_LEN) != 0) {\n"
            + "        return -EIO;\n"
            + "    }\n"
            + "    return 0;\n"
            + "}\n";

    public static void main(String[] args) {
        var report = CodeRuleEngine.check("spi_sensor.c", BAD_SPI);
        var markers = CodeRuleMarkers.from(report);
        check(markers.size() == 2, "two findings become two markers, got " + markers.size());
        var rel01 = markers.get(0);
        check(rel01.ruleId().equals("REL-01") && rel01.line() == 3
                        && rel01.severity().equals("error")
                        && rel01.location().equals("spi_sensor.c:3"),
                "REL-01 maps to an error marker on the right line");
        check(rel01.message().contains("[REL-01]") && rel01.message().contains("spi_transfer")
                        && rel01.message().contains("Fix:"),
                "marker message names the rule, the problem and the fix");
        var hp03 = markers.get(1);
        check(hp03.ruleId().equals("HP-03") && hp03.line() == 4
                        && hp03.severity().equals("warning"),
                "HP-03 maps to a warning marker on the right line");

        // Clean code maps to no markers.
        check(CodeRuleMarkers.from(CodeRuleEngine.check("spi_sensor.c", GOOD_SPI)).isEmpty(),
                "clean code produces no markers");

        // Scan output: the engine summary first, one line per finding.
        String output = CodeRuleMarkers.formatReport(report);
        check(output.startsWith(report.summary()),
                "scan output starts with the engine summary");
        check(output.contains("spi_sensor.c:3 [REL-01] error:")
                        && output.contains("spi_sensor.c:4 [HP-03] warning:"),
                "scan output lists each finding with file, line, rule and severity");
        check(CodeRuleMarkers.formatReport(
                        CodeRuleEngine.check("spi_sensor.c", GOOD_SPI)).equals(
                        CodeRuleEngine.check("spi_sensor.c", GOOD_SPI).summary()),
                "a clean scan reports only the summary");

        // Config warnings ride along in the scan output.
        var warned = CodeRuleEngine.check("spi_sensor.c", BAD_SPI,
                CodeRuleConfigLoader.load("version: 1\nseverity:\n  NOPE-99: required\n"));
        check(!warned.configWarnings().isEmpty()
                        && CodeRuleMarkers.formatReport(warned).contains("Config warnings:"),
                "loader warnings appear in the scan output");

        // Off-list: turning REL-01 off hides its marker, HP-03 stays.
        var offReport = CodeRuleEngine.check("spi_sensor.c", BAD_SPI,
                CodeRuleConfigLoader.load("version: 1\noff:\n  - REL-01\n"));
        var offMarkers = CodeRuleMarkers.from(offReport);
        check(offMarkers.size() == 1 && offMarkers.get(0).ruleId().equals("HP-03"),
                "off-list hides the rule's marker");

        // Severity overrides change how a finding is reported, never whether it runs.
        var overridden = CodeRuleEngine.check("spi_sensor.c", BAD_SPI,
                CodeRuleConfigLoader.load("version: 1\nseverity:\n  REL-01: advisory\n  HP-03: required\n"));
        var flipped = CodeRuleMarkers.from(overridden);
        check(flipped.get(0).severity().equals("warning")
                        && flipped.get(1).severity().equals("error"),
                "severity override turns an error into a warning and a warning into an error");

        // Source-file recognition, case-insensitive, and the size bound.
        check(CodeRuleMarkers.isSourceFile("sensor.c") && CodeRuleMarkers.isSourceFile("sensor.H")
                        && CodeRuleMarkers.isSourceFile("main.cpp")
                        && CodeRuleMarkers.isSourceFile("driver.cxx"),
                "C and C++ extensions are source files");
        check(!CodeRuleMarkers.isSourceFile("board.dts") && !CodeRuleMarkers.isSourceFile("app.py")
                        && !CodeRuleMarkers.isSourceFile("readme.txt")
                        && !CodeRuleMarkers.isSourceFile(null)
                        && !CodeRuleMarkers.isSourceFile(""),
                "other files and null are not source files");
        check(!CodeRuleMarkers.tooLarge(CodeRuleMarkers.MAX_FILE_BYTES)
                        && CodeRuleMarkers.tooLarge(CodeRuleMarkers.MAX_FILE_BYTES + 1),
                "the size bound refuses files over the limit");

        // Whole-project summary wording.
        check(CodeRuleMarkers.projectSummary("app", 3, 5, 2)
                        .equals("Scanned 3 files in app: 5 findings (2 required, 3 advisory)."),
                "project summary counts files, findings and required findings");
        check(CodeRuleMarkers.projectSummary("app", 1, 1, 1)
                        .equals("Scanned 1 file in app: 1 finding (1 required, 0 advisory)."),
                "project summary uses singular wording for one file and one finding");

        // Null input never throws: an empty marker list is the safe answer.
        check(CodeRuleMarkers.from(null).isEmpty(), "a null report maps to no markers");

        System.out.println("CodeRuleMarkersTests PASS: " + checks + " checks");
    }
}
