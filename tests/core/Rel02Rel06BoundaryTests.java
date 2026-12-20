// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

public final class Rel02Rel06BoundaryTests {
    private static int checks;
    private static List<CodeFinding> poll(String source) {
        return new Rel02HardwareWaitRule().check("app.c", List.of(source.split("\\R", -1)));
    }
    private static List<CodeFinding> isr(String source) {
        return new Rel06IsrBlockingRule().check("app.c", List.of(source.split("\\R", -1)));
    }
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }
    private static String registration(String body) {
        return "void h(void *p) {\n" + body + "\n}\n"
                + "void init(void) { irq_connect_dynamic(IRQ, PRI, h, NULL, 0); }\n";
    }
    public static void main(String[] args) {
        for (String source : List.of("// comment \\ \nwhile (sys_read32(REG));",
                "// comment \\\t\nwhile (sys_read32(REG));",
                "// comment ??/\nwhile (sys_read32(REG));",
                "void f(void) <% while (sys_read32(REG)); %>",
                "// comment \\\nwhile (sys_read32(REG));",
                "const char *s = R\"(while (sys_read32(REG));)\";")) {
            check(poll(source).isEmpty(), "unsupported lexical input");
        }
        for (String source : List.of("while (sys_read32(REG));", "while (!gpio_pin_get(dev, PIN)) {}",
                "while ((sys_read32(REG) & READY) == 0U) { k_busy_wait(DELAY); }",
                "while (uart_irq_rx_ready(dev)) k_yield();")) {
            check(poll(source).size() == 1, "ordinary direct polling");
        }
        for (String source : List.of("while (sys_read32(REG) && retries-- > 0) {}",
                "while (sys_read32(REG) && k_uptime_get() < deadline) {}",
                "while (1) { service(); }", "do { service(); } while (sys_read32(REG));",
                "// while (sys_read32(REG));", "const char *s = \"while (sys_read32(REG));\";",
                "while (custom_ready(dev));", "while (sys_read32(REG)")) {
            check(poll(source).isEmpty(), "existing polling scope");
        }
        var uncertain = poll("// header\nwhile (sys_read32(REG)) { if (expired()) break; }").get(0);
        check(uncertain.line() == 2 && uncertain.severity() == CodeSeverity.ADVISORY
                && uncertain.message().contains("Termination unknown"), "uncertain termination and location");
        String shadow = "void irq_connect_dynamic(int a, int b, void (*cb)(void *), void *p, int flags) {}\n";
        check(isr(shadow + registration("k_sleep(K_FOREVER);")).isEmpty(), "local registration name is not ISR evidence");
        check(isr(registration("k_sleep(K_FOREVER);") + shadow).isEmpty(), "definition after registration");
        check(isr(registration("k_sleep(K_FOREVER);")).size() == 1, "real dynamic registration candidate");
        check(isr("ISR_DIRECT_DECLARE(h) { k_yield(); return 1; }").size() == 1, "direct ISR");
        check(isr(registration("k_sem_take(&s, K_FOREVER);")).get(0).message().contains("unbounded"), "forever timeout");
        check(isr(registration("k_sem_take(&s, ((K_NO_WAIT))); ")).isEmpty(), "no wait");
        check(isr(registration("k_sem_take(&s, delay);")).get(0).message().contains("not established"), "unknown timeout");
        check(isr(registration("k_mutex_lock(&m, K_NO_WAIT);")).size() == 1, "mutex thread only");
        check(isr(registration("helper();") + "void helper(void) { k_sleep(K_FOREVER); helper(); }").size() == 1, "cyclic graph");
        check(isr(registration("k_work_submit(&work);") + "void worker(void) { k_sleep(K_FOREVER); }").isEmpty(), "deferred work");
        check(isr(registration("obj.k_sleep(K_FOREVER); ptr->k_sleep(K_FOREVER);")).isEmpty(), "member calls");
        check(isr(registration("k_sleep(K_FOREVER);") + "{").isEmpty(), "malformed delimiters");
        check(isr(registration("k_sleep(K_FOREVER);") + "#define X \\ \nY").isEmpty(), "unsupported ISR splice");
        var finding = isr(registration("k_sleep(K_FOREVER);")).get(0);
        check(finding.line() == 2 && finding.severity() == CodeSeverity.ADVISORY, "ISR location and severity");
        System.out.println("Rel02Rel06BoundaryTests PASS: " + checks + " checks");
    }
}
