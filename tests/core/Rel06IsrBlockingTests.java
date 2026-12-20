// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

public final class Rel06IsrBlockingTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static List<CodeFinding> scan(String source) {
        return new Rel06IsrBlockingRule().check("app.c", List.of(source.split("\\R", -1)));
    }

    private static String registered(String body) {
        return "void handler(const void *p) {\n" + body + "\n}\n"
                + "void init(void) { IRQ_CONNECT(IRQ, PRI, handler, NULL, 0); }\n";
    }

    public static void main(String[] args) {
        var lock = scan(registered("k_mutex_lock(&m, K_NO_WAIT);"));
        check(lock.size() == 1 && lock.get(0).line() == 2, "mutex forbidden even no wait");
        check(lock.get(0).ruleId().equals("REL-06") && lock.get(0).severity() == CodeSeverity.ADVISORY,
                "stable rule and advisory severity");
        check(scan(registered("k_sem_take(&s, K_FOREVER);")).get(0).message().contains("unbounded"), "forever");
        check(scan(registered("k_sem_take(&s, K_MSEC(10));")).size() == 1, "finite wait candidate");
        check(scan(registered("k_sem_take(&s, timeout);")).get(0).message().contains("not established"), "unknown timeout");
        check(scan(registered("k_sem_take(&s, (K_NO_WAIT));")).isEmpty(), "no wait");
        check(scan(registered("k_msgq_put(&q, &data, K_NO_WAIT); k_sem_give(&s);")).isEmpty(), "nonwaiting APIs");
        check(scan(registered("k_msgq_get(&q, &data, K_FOREVER);")).size() == 1, "queue wait");
        check(scan(registered("k_sleep(K_MSEC(1)); k_yield();")).size() == 2, "thread-only scheduling");
        check(scan(registered("k_busy_wait(1);")).isEmpty(), "busy wait not a scheduler block");
        check(scan("void timer_isr(void) { k_sleep(K_FOREVER); }").isEmpty(), "name not evidence");
        check(scan("void task(void) { k_sleep(K_FOREVER); }").isEmpty(), "ordinary thread");
        check(scan(registered("helper();") + "void helper(void) { next(); } void next(void) { k_sleep(K_FOREVER); helper(); }").size() == 1, "transitive and cyclic same-file graph");
        check(scan(registered("k_work_submit(&work);") + "void worker(void) { k_sleep(K_FOREVER); }").isEmpty(), "work submission is not a direct call");
        check(scan("ISR_DIRECT_DECLARE(my_irq) { k_mutex_unlock(&m); return 1; }").size() == 1, "direct ISR macro");
        check(scan("void h(void) { k_sleep(K_FOREVER); } void init(void) { IRQ_DIRECT_CONNECT(IRQ, PRI, h, 0); }").size() == 1, "direct registration");
        check(scan("void h(void *p) { k_sleep(K_FOREVER); } void init(void) { irq_connect_dynamic(IRQ, PRI, h, p, 0); }").size() == 1, "dynamic registration");
        check(scan(registered("// k_sleep(K_FOREVER);\nconst char *s = \"k_sleep(K_FOREVER)\";")).isEmpty(), "comments and literals");
        check(scan(registered("obj.k_sleep(K_FOREVER); ptr->k_sleep(K_FOREVER);")).isEmpty(), "member calls");
        check(scan(registered("k_sem_take(&s);")).isEmpty(), "wrong arity unknown");
        check(scan(registered("k_sem_take(&s, K_FOREVER);") + "{").isEmpty(), "malformed delimiters");
        check(scan(registered("k_sleep(K_FOREVER);") + " ".repeat(262144)).isEmpty(), "bounded input");
        check(scan(registered("k_sleep(K_FOREVER);") + "void handler(void) {}").isEmpty(), "ambiguous definition");
        check(scan(registered("k_sleep(K_FOREVER);") + "#define X \\\nY").isEmpty(), "unsupported splice");
        var config = CodeRuleConfigLoader.load("severity:\n  REL-06: required\n");
        check(config.warnings().isEmpty() && CodeRuleEngine.check("app.c",
                registered("k_mutex_lock(&m, K_NO_WAIT);"), config).errors().stream()
                .anyMatch(f -> f.ruleId().equals("REL-06")), "required override");
        var off = CodeRuleConfigLoader.load("off:\n  - REL-06\n");
        check(CodeRuleEngine.check("app.c", registered("k_sleep(K_FOREVER);"), off).findings().stream()
                .noneMatch(f -> f.ruleId().equals("REL-06")), "off override");
        System.out.println("Rel06IsrBlockingTests PASS: " + checks + " checks");
    }
}
