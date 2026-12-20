// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.UUID;

/** Illustrative synchronous periodic/sporadic-at-minimum-interval workload, not worst-case proof. */
public final class VisualSchedulingTimeline {
    private VisualSchedulingTimeline() { }
    public static final long MAX_HORIZON_US = 1_000_000_000L;
    private static final int MAX_JOBS = 10_000, MAX_TASKS = 64;
    public record Lane(UUID id, String name, int priority) { }
    public record Slice(int lane, long startUs, long endUs) { }
    public record Job(int lane, long releaseUs, long deadlineUs, Long completionUs, boolean missed) { }
    public record Result(long horizonUs, List<Lane> lanes, List<Slice> slices, List<Job> jobs) {
        public Result {
            lanes = List.copyOf(lanes); slices = List.copyOf(slices); jobs = List.copyOf(jobs);
        }
    }
    private static final class Pending {
        final int lane;
        final long release, deadline;
        long remaining;
        Long completion;
        Pending(int lane, long release, ThreadSettings t) {
            this.lane = lane; this.release = release; this.deadline = release + t.deadlineUs();
            remaining = t.wcetUs();
        }
    }
    public static Result simulate(VisualSystemModel model, long horizonUs) {
        if (horizonUs <= 0 || horizonUs > MAX_HORIZON_US)
            throw new IllegalArgumentException("Horizon must be 1..1000000000 microseconds.");
        var nodes = model.nodes().stream().filter(n -> n.kind() == Kind.THREAD).toList();
        if (nodes.isEmpty() || nodes.size() > MAX_TASKS)
            throw new IllegalArgumentException("Timeline supports 1..64 threads.");
        List<Lane> lanes = new ArrayList<>();
        List<ThreadSettings> settings = new ArrayList<>();
        var priorities = new HashSet<Integer>();
        long totalJobs = 0;
        for (Node n : nodes) {
            ThreadSettings t = model.threadSettings(n.id()).orElseThrow(
                    () -> new IllegalArgumentException(n.name() + ": thread settings required."));
            if (t.activation() == Activation.APERIODIC || t.wcetUs() <= 0 || t.deadlineUs() <= 0
                    || t.deadlineUs() > t.intervalUs() || t.priority() < 0 || t.priority() > 126
                    || !priorities.add(t.priority()))
                throw new IllegalArgumentException(n.name() + ": requires known constrained timing and unique preemptible priority.");
            if (t.deadlineUs() > Long.MAX_VALUE - horizonUs)
                throw new IllegalArgumentException(n.name() + ": deadline exceeds timeline numeric range.");
            totalJobs += 1 + (horizonUs - 1) / t.intervalUs();
            if (totalJobs > MAX_JOBS)
                throw new IllegalArgumentException("Too many releases; shorten the timeline (maximum 10000 jobs).");
            lanes.add(new Lane(n.id(), n.name(), t.priority()));
            settings.add(t);
        }
        long[] releases = new long[lanes.size()];
        var ready = new PriorityQueue<Pending>(Comparator
                .comparingInt((Pending p) -> lanes.get(p.lane).priority())
                .thenComparingLong(p -> p.release));
        List<Pending> all = new ArrayList<>();
        List<Slice> slices = new ArrayList<>();
        long now = 0;
        while (now < horizonUs) {
            long next = horizonUs;
            for (int i = 0; i < releases.length; i++) {
                if (releases[i] == now) {
                    var p = new Pending(i, now, settings.get(i));
                    all.add(p); ready.add(p);
                    releases[i] = now + Math.min(horizonUs - now, settings.get(i).intervalUs());
                }
                next = Math.min(next, releases[i]);
            }
            Pending running = ready.peek();
            if (running != null) {
                next = now + Math.min(next - now, running.remaining);
                slices.add(new Slice(running.lane, now, next));
                running.remaining -= next - now;
                if (running.remaining == 0) { running.completion = next; ready.remove(); }
            } else slices.add(new Slice(-1, now, next));
            now = next;
        }
        List<Job> jobs = all.stream().map(p -> new Job(p.lane, p.release, p.deadline, p.completion,
                p.completion != null ? p.completion > p.deadline : p.deadline <= horizonUs)).toList();
        return new Result(horizonUs, lanes, slices, jobs);
    }
}
