// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.math.BigInteger;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Ideal single-core fixed-priority analysis, not measured or qualified target behavior. */
public final class VisualSchedulingAnalysis {
    private VisualSchedulingAnalysis() { }
    private static final int MAX_TERMS = 100_000;
    public enum Rms { PASS, ABOVE_BOUND, NOT_APPLICABLE, NUMERIC_BOUNDARY }
    public enum Verdict { MEETS_BASELINE, EXCEEDS_DEADLINE, NOT_ANALYZED, WORK_LIMIT }
    public record Task(UUID id, String name, ThreadSettings settings, Double utilization,
            Verdict verdict, Long responseUs) { }
    public record Report(List<Task> tasks, double knownUtilization, boolean completeUtilization,
            boolean overload, Rms rms, Double rmsBound, List<String> limitations) {
        public Report { tasks = List.copyOf(tasks); limitations = List.copyOf(limitations); }
    }
    private record Entry(Node node, ThreadSettings settings) { }

    /** Conservative common bounds for all tasks and one sporadic interrupt stream. */
    public record Interference(long jitterUs, long blockingUs, long isrWcetUs, long isrIntervalUs) {
        public Interference {
            if (jitterUs < 0 || blockingUs < 0 || isrWcetUs < 0 || isrIntervalUs < 0
                    || (isrWcetUs == 0) != (isrIntervalUs == 0) || isrWcetUs > isrIntervalUs)
                throw new IllegalArgumentException("Use nonnegative bounds and either zero ISR values or 0 < ISR WCET <= ISR interval.");
        }
        public boolean active() { return jitterUs != 0 || blockingUs != 0 || isrWcetUs != 0; }
    }
    public static Report analyze(VisualSystemModel model) {
        return analyze(model, new Interference(0, 0, 0, 0));
    }
    public static Report analyze(VisualSystemModel model, Interference bounds) {
        List<Entry> entries = new ArrayList<>();
        List<String> limitations = new ArrayList<>();
        limitations.add(bounds.active()
                ? "Conditional extended model: one CPU, fully preemptive fixed priorities; common release jitter=" + bounds.jitterUs()
                    + " us, blocking=" + bounds.blockingUs() + " us, ISR C/T=" + bounds.isrWcetUs() + "/" + bounds.isrIntervalUs()
                    + " us. Response measured from nominal release. Other overhead is excluded."
                : "Conditional baseline: one CPU, fully preemptive fixed priorities, independent releases, zero blocking, jitter, interrupts and scheduling overhead.");
        limitations.add("WCET and release intervals are user assumptions, not measured evidence. No runtime guarantee.");
        if (!model.links().isEmpty())
            limitations.add("Graph relationships may introduce blocking, suspension or dependencies; only the supplied blocking bound is included; suspension and dependencies are not modeled.");
        if (model.nodes().stream().anyMatch(n -> n.kind() == Kind.TIMER))
            limitations.add("Timer callbacks and other ISR/workqueue execution are not independently modeled; only the supplied ISR stream is included.");
        boolean complete = true, eligible = true, rmsEligible = true;
        BigInteger numerator = BigInteger.ZERO, denominator = BigInteger.ONE;
        Set<Integer> priorities = new HashSet<>();
        for (Node n : model.nodes()) {
            if (n.kind() != Kind.THREAD) continue;
            ThreadSettings t = model.threadSettings(n.id()).orElse(null);
            entries.add(new Entry(n, t));
            if (t == null || t.intervalUs() == 0 || t.wcetUs() == 0) {
                complete = false;
                eligible = false;
                limitations.add(n.name() + ": missing WCET/release interval or aperiodic activation.");
            } else {
                BigInteger c = BigInteger.valueOf(t.wcetUs()), p = BigInteger.valueOf(t.intervalUs());
                numerator = numerator.multiply(p).add(c.multiply(denominator));
                denominator = denominator.multiply(p);
                BigInteger gcd = numerator.gcd(denominator);
                numerator = numerator.divide(gcd); denominator = denominator.divide(gcd);
            }
            if (t == null) continue;
            if (t.deadlineUs() == 0 || t.deadlineUs() > t.intervalUs()) {
                eligible = false;
                limitations.add(n.name() + ": response analysis requires 0 < deadline ≤ release interval.");
            }
            if (t.priority() < 0 || t.priority() > 126) {
                eligible = false;
                limitations.add(n.name() + ": unsupported cooperative/reserved/out-of-range priority.");
            }
            if (!priorities.add(t.priority())) {
                eligible = false;
                limitations.add(n.name() + ": shared priority; time slicing and FIFO interference not modeled.");
            }
            if (t.activation() != Activation.PERIODIC || t.deadlineUs() != t.intervalUs()) rmsEligible = false;
        }
        if (entries.isEmpty()) { complete = false; eligible = false; limitations.add("No threads."); }
        entries.sort(Comparator.comparingInt((Entry e) -> e.settings() == null ? Integer.MAX_VALUE : e.settings().priority())
                .thenComparing(e -> e.node().id().toString()));
        if (bounds.isrWcetUs() != 0) {
            BigInteger p = BigInteger.valueOf(bounds.isrIntervalUs());
            numerator = numerator.multiply(p).add(BigInteger.valueOf(bounds.isrWcetUs()).multiply(denominator));
            denominator = denominator.multiply(p);
            limitations.add("CPU demand includes the configured interrupt stream, but not blocking time or other overhead.");
        }
        double utilization = new BigDecimal(numerator).divide(new BigDecimal(denominator), MathContext.DECIMAL128).doubleValue();
        boolean overload = numerator.compareTo(denominator) > 0;
        Rms rms = Rms.NOT_APPLICABLE;
        Double bound = null;
        if (eligible && rmsEligible && !bounds.active()) {
            boolean ordered = true;
            for (int i = 1; i < entries.size(); i++)
                if (entries.get(i - 1).settings().intervalUs() > entries.get(i).settings().intervalUs()) ordered = false;
            if (ordered) {
                int count = entries.size();
                bound = count * Math.expm1(Math.log(2.0) / count);
                if (count == 1) rms = overload ? Rms.ABOVE_BOUND : Rms.PASS;
                else if (Math.abs(utilization - bound) <= 1e-12) rms = Rms.NUMERIC_BOUNDARY;
                else rms = utilization < bound ? Rms.PASS : Rms.ABOVE_BOUND;
            } else limitations.add("Configured priorities are not rate-monotonic.");
        }
        if (rms == Rms.ABOVE_BOUND) limitations.add("Above the RMS sufficient bound does not prove a missed deadline.");
        List<Task> tasks = new ArrayList<>();
        int terms = 0;
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            ThreadSettings t = entry.settings();
            Double u = t == null || t.intervalUs() == 0 || t.wcetUs() == 0
                    ? null : (double) t.wcetUs() / t.intervalUs();
            Verdict verdict = Verdict.NOT_ANALYZED;
            Long response = null;
            if (eligible) {
                long d = t.deadlineUs();
                if (bounds.jitterUs() > d || t.wcetUs() > d - bounds.jitterUs()
                        || bounds.blockingUs() > d - bounds.jitterUs() - t.wcetUs())
                    verdict = Verdict.EXCEEDS_DEADLINE;
                else {
                    d -= bounds.jitterUs();
                    long base = t.wcetUs() + bounds.blockingUs(), r = base;
                    while (true) {
                        long next = base;
                        boolean exceeds = false, limited = false;
                        for (int j = 0; j < i; j++) {
                            if (terms >= MAX_TERMS) { limited = true; break; }
                            terms++;
                            ThreadSettings hp = entries.get(j).settings();
                            // BigInteger avoids overflow when adding release jitter.
                            BigInteger period = BigInteger.valueOf(hp.intervalUs());
                            BigInteger jobs = BigInteger.valueOf(r).add(BigInteger.valueOf(bounds.jitterUs()))
                                    .add(period).subtract(BigInteger.ONE).divide(period);
                            if (jobs.compareTo(BigInteger.valueOf((d - next) / hp.wcetUs())) > 0) { exceeds = true; break; }
                            next += jobs.longValueExact() * hp.wcetUs();
                        }
                        if (!limited && !exceeds && bounds.isrWcetUs() != 0) {
                            if (terms >= MAX_TERMS) limited = true;
                            else {
                                terms++;
                                long p = bounds.isrIntervalUs();
                                long jobs = r / p + (r % p == 0 ? 0 : 1);
                                if (jobs > (d - next) / bounds.isrWcetUs()) exceeds = true;
                                else next += jobs * bounds.isrWcetUs();
                            }
                        }
                        if (limited) { verdict = Verdict.WORK_LIMIT; break; }
                        if (exceeds) { verdict = Verdict.EXCEEDS_DEADLINE; break; }
                        if (next == r) { verdict = Verdict.MEETS_BASELINE; response = r + bounds.jitterUs(); break; }
                        r = next;
                    }
                }
            }
            tasks.add(new Task(entry.node().id(), entry.node().name(), t, u, verdict, response));
        }
        if (tasks.stream().anyMatch(t -> t.verdict() == Verdict.WORK_LIMIT))
            limitations.add("Response-time work budget exhausted; affected tasks are inconclusive.");
        return new Report(tasks, utilization, complete, overload, rms, bound, limitations);
    }
}
