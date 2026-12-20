// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import java.util.List;

/** REL-01, HP-03 and R-02: bad code flagged, good code passes, config applies. No hardware used. */
public final class CodeRuleEngineTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }
    private static CodeFinding only(CodeRuleEngine.Report report) {
        check(report.findings().size() == 1, "exactly one finding, got " + report.findings().size());
        return report.findings().get(0);
    }

    public static void main(String[] args) {
        // REL-01: a bare transfer call is flagged, required, on the right line.
        var bare = CodeRuleEngine.check("spi_sensor.c",
                "int spi_write_reg(uint8_t reg, uint8_t value) {\n"
                + "    uint8_t buf[2] = {reg, value};\n"
                + "    spi_transfer(buf, len);\n"
                + "    return 0;\n"
                + "}\n");
        var rel01 = only(bare);
        check(rel01.ruleId().equals("REL-01") && rel01.pack().equals("RELIABILITY")
                && rel01.severity() == CodeSeverity.REQUIRED && rel01.line() == 3
                && rel01.message().contains("spi_transfer") && rel01.fix().contains("return value"),
                "REL-01 flags a discarded transfer return value");
        check(bare.hasErrors() && bare.summary().contains("1 finding"),
                "REL-01 finding is an error and the summary counts it");

        // REL-01: checked forms pass — if, assignment and return.
        var checked = CodeRuleEngine.check("spi_sensor.c",
                "int spi_write_reg(uint8_t reg, uint8_t value) {\n"
                + "    uint8_t buf[2] = {reg, value};\n"
                + "    if (spi_transfer(buf, 2) != 0) {\n"
                + "        return -EIO;\n"
                + "    }\n"
                + "    int ret = spi_read(buf, 2);\n"
                + "    return spi_write(buf, 2);\n"
                + "}\n");
        check(checked.findings().stream().noneMatch(f -> f.ruleId().equals("REL-01")),
                "REL-01 passes checked return values");

        // REL-01: a call named only in a comment or a string is not code.
        var words = CodeRuleEngine.check("spi_sensor.c",
                "// spi_transfer(buf, 2) is called by the caller\n"
                + "const char *note = \"spi_transfer(buf, 2)\";\n");
        check(words.findings().stream().noneMatch(f -> f.ruleId().equals("REL-01")),
                "REL-01 ignores comments and string literals");

        // REL-01: a declaration-looking line (a * in the arguments) is not flagged.
        var proto = CodeRuleEngine.check("spi_sensor.h",
                "int spi_read(uint8_t *buf, size_t len);\n");
        check(proto.findings().stream().noneMatch(f -> f.ruleId().equals("REL-01")),
                "REL-01 does not flag a prototype-looking line");

        // REL-01: unrelated bare calls (no fallible name) are not flagged.
        var other = CodeRuleEngine.check("main.c", "k_sleep(K_MSEC(100));\n");
        check(other.findings().stream().noneMatch(f -> f.ruleId().equals("REL-01")),
                "REL-01 only watches fallible names");

        // HP-03: bare numbers in code are flagged, advisory, naming the literal.
        var magic = CodeRuleEngine.check("spi_sensor.c", "spi_init(3, 8000000);\n");
        var hp03 = only(magic);
        check(hp03.ruleId().equals("HP-03") && hp03.pack().equals("HUMAN-PATTERN")
                && hp03.severity() == CodeSeverity.ADVISORY && hp03.line() == 1
                && hp03.message().contains("3"),
                "HP-03 flags a magic number as advisory");
        check(!magic.hasErrors(), "advisory-only findings do not block");

        // HP-03: the spec example — a number inside a nested call is still magic.
        var nested = CodeRuleEngine.check("spi_sensor.c", "k_sleep(K_MSEC(500));\n");
        check(nested.findings().size() == 1
                && nested.findings().get(0).message().contains("500"),
                "HP-03 flags a magic number inside a nested call");

        // HP-03: named constants, array sizes, 0 and 1 pass.
        var named = CodeRuleEngine.check("spi_sensor.c",
                "#define SENSOR_SPI_MODE 3\n"
                + "#define SENSOR_SPI_HZ 8000000\n"
                + "uint8_t buf[2];\n"
                + "int x = 0;\n"
                + "int y = 1;\n"
                + "spi_init(SENSOR_SPI_MODE, SENSOR_SPI_HZ);\n");
        check(named.findings().stream().noneMatch(f -> f.ruleId().equals("HP-03")),
                "HP-03 passes named constants, array sizes, 0 and 1");

        // R-02: an assigned secret literal and a private key block are flagged.
        var secret = CodeRuleEngine.check("config.c",
                "const char *api_key = \"sk-live-abcdef123456\";\n"
                + "const char *pem = \"-----BEGIN RSA PRIVATE KEY-----\";\n");
        check(secret.findings().size() == 2
                && secret.findings().stream().allMatch(f -> f.ruleId().equals("R-02")
                        && f.severity() == CodeSeverity.REQUIRED),
                "R-02 flags an assigned secret and a private key block");
        check(secret.findings().get(0).line() == 1 && secret.findings().get(1).line() == 2,
                "R-02 findings carry the right lines, in order");

        // R-02: a bare declaration and a secret named only in a comment pass.
        var clean = CodeRuleEngine.check("config.c",
                "const char *password;\n"
                + "/* password = \"hunter2\" */\n"
                + "const char *note = \"hello\";\n");
        check(clean.findings().stream().noneMatch(f -> f.ruleId().equals("R-02")),
                "R-02 passes declarations, comments and ordinary strings");

        // Engine: turning a rule off removes only that rule's findings.
        var config = CodeRuleConfigLoader.load(
                "version: 1\n"
                + "off:\n"
                + "  - REL-01\n");
        var off = CodeRuleEngine.check("spi_sensor.c",
                "spi_transfer(buf, 2);\nspi_init(3, 8000000);\n", config);
        check(off.findings().stream().noneMatch(f -> f.ruleId().equals("REL-01"))
                && off.findings().stream().anyMatch(f -> f.ruleId().equals("HP-03")),
                "off list disables one rule and leaves the others running");

        // Engine: a severity override changes how a finding is reported.
        var raised = CodeRuleConfigLoader.load(
                "version: 1\n"
                + "severity:\n"
                + "  HP-03: required\n");
        var raisedReport = CodeRuleEngine.check("spi_sensor.c", "spi_init(3, 8000000);\n", raised);
        check(raisedReport.findings().size() == 1
                && raisedReport.findings().get(0).severity() == CodeSeverity.REQUIRED
                && raisedReport.hasErrors(),
                "severity override raises an advisory finding to required");

        // Engine: findings come back ordered by line, then rule ID.
        var ordered = CodeRuleEngine.check("mixed.c",
                "spi_init(3, 8000000);\n"
                + "spi_transfer(buf, len);\n");
        check(ordered.findings().size() == 2
                && ordered.findings().get(0).line() == 1
                && ordered.findings().get(1).line() == 2,
                "findings are ordered by line");

        // Engine: null and empty content never throw and yield no findings.
        check(CodeRuleEngine.check("empty.c", null).findings().isEmpty()
                && CodeRuleEngine.check("empty.c", "").findings().isEmpty(),
                "null and empty files check clean");

        // REL-02: direct hardware polling, including multiline and empty loops.
        String poll = "while (\n (sys_read32(REG) & READY) == 0U\n) { k_busy_wait(DELAY); }\n";
        var waits = CodeRuleEngine.check("sensor.c", poll).findings().stream()
                .filter(f -> f.ruleId().equals("REL-02")).toList();
        check(waits.size() == 1 && waits.get(0).line() == 1
                && waits.get(0).severity() == CodeSeverity.ADVISORY
                && waits.get(0).message().contains("no visible timeout"), "REL-02 direct polling");
        check(rel02("while (!gpio_pin_get(dev, PIN));") == 1, "empty poll");
        check(rel02("while (uart_irq_rx_ready(dev)) { }") == 1, "empty block");
        check(rel02("while (sys_read32(REG) == 0U) k_yield();") == 1, "delay statement");
        check(rel02("while (!gpio_pin_get(dev, PIN) && retries-- > 0) {}") == 0,
                "explicit counter guard outside direct pattern");
        check(rel02("while (sys_read32(REG) == 0U && k_uptime_get() < deadline) {}") == 0,
                "explicit deadline guard outside direct pattern");
        check(rel02("while (1) { service(); k_sleep(K_FOREVER); }") == 0,
                "intentional service loop not classified as hardware polling");
        check(rel02("// while (sys_read32(REG));\n/* while (gpio_pin_get(d,p)); */\n"
                + "const char *s = \"while (sys_read32(REG));\";") == 0, "comments and literals");
        check(rel02("#define POLL while (sys_read32(REG));") == 0, "macro definition");
        check(rel02("do { service(); } while (sys_read32(REG));") == 0, "braced do/while");
        check(rel02("while (sys_read32(REG)") == 0, "malformed condition");
        check(rel02("while (custom_ready(dev));") == 0, "unknown API");
        check(rel02("while (sys_read32(REG) && other()) {}") == 0, "compound condition");
        var unknown = CodeRuleEngine.check("sensor.c",
                "while (sys_read32(REG)) { if (expired()) break; }").findings().stream()
                .filter(f -> f.ruleId().equals("REL-02")).toList();
        check(unknown.size() == 1 && unknown.get(0).message().contains("Termination unknown"),
                "body exit not asserted safe or endless");
        var strict = CodeRuleConfigLoader.load("severity:\n  REL-02: required\n");
        check(CodeRuleEngine.check("sensor.c", poll, strict).errors().stream()
                .anyMatch(f -> f.ruleId().equals("REL-02")), "explicit required override");
        var disabled = CodeRuleConfigLoader.load("off:\n  - REL-02\n");
        check(CodeRuleEngine.check("sensor.c", poll, disabled).findings().stream()
                .noneMatch(f -> f.ruleId().equals("REL-02")), "explicit off override");
        check(rel02(" ".repeat(262144) + "while (sys_read32(REG));") == 0, "bounded input");
        check(rel02("while (sys_read32(REG" + "(".repeat(200) + "));") == 0,
                "bounded malformed expression");

        System.out.println("CodeRuleEngineTests PASS: " + checks + " checks");
    }
    private static long rel02(String source) {
        return CodeRuleEngine.check("sensor.c", source).findings().stream()
                .filter(f -> f.ruleId().equals("REL-02")).count();
    }
}
