// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Structural resource-risk screening. Edges declare possible operations, not execution order. */
public final class VisualResourceAnalysis {
    private VisualResourceAnalysis() { }
    public enum Code {
        MUTEX_CYCLE, PRIORITY_CONTENTION, PRIORITY_INVERSION_EXPOSURE,
        LOCK_WITHOUT_UNLOCK, UNLOCK_WITHOUT_LOCK, QUEUE_NO_PRODUCER, QUEUE_NO_CONSUMER,
        SEMAPHORE_NO_GIVER, EVENT_UNSATISFIED_MASK, EVENT_CLEAR_OVERLAP,
        TIMER_NO_START, TIMER_MULTIPLE_STARTERS, MISSING_SETTINGS, GENERIC_LINKS
    }
    public record Finding(Code code, List<UUID> nodes, String detail) {
        public Finding { nodes = List.copyOf(nodes); }
    }
    public record Report(List<Finding> findings, List<String> limitations) {
        public Report { findings = List.copyOf(findings); limitations = List.copyOf(limitations); }
    }

    public static Report analyze(VisualSystemModel model) {
        List<Finding> findings = new ArrayList<>();
        List<Node> nodes = model.nodes().stream().sorted(Comparator.comparing(n -> n.id().toString())).toList();
        Map<UUID, List<Link>> incoming = new HashMap<>();
        Map<UUID, ThreadSettings> settings = new HashMap<>();
        Map<UUID, List<UUID>> mutexForest = new LinkedHashMap<>();
        for (Node n : nodes) {
            if (n.kind() == Kind.THREAD) {
                model.threadSettings(n.id()).ifPresent(t -> settings.put(n.id(), t));
                if (!settings.containsKey(n.id())) add(findings, Code.MISSING_SETTINGS, n.id(), "Thread settings are missing.");
            }
        }
        List<Link> links = model.links().stream().sorted(Comparator.comparing((Link l) -> l.target().toString())
                .thenComparing(l -> l.source().toString()).thenComparing(l -> l.operation().name())
                .thenComparingLong(Link::mask)).toList();
        Set<UUID> generic = new LinkedHashSet<>();
        for (Link l : links) {
            if (l.operation() == Operation.GENERIC) {
                generic.add(l.source()); generic.add(l.target());
            } else incoming.computeIfAbsent(l.target(), k -> new ArrayList<>()).add(l);
        }
        if (!generic.isEmpty()) findings.add(new Finding(Code.GENERIC_LINKS, List.copyOf(generic),
                "Generic relationships have no operation semantics and are excluded."));

        for (Node n : nodes) {
            if (!VisualSystemModel.isResource(n.kind())) continue;
            List<Link> uses = incoming.getOrDefault(n.id(), List.of());
            ResourceSettings resource = model.resourceSettings(n.id()).orElse(null);
            if (resource == null) add(findings, Code.MISSING_SETTINGS, n.id(), "Resource settings are missing.");
            Map<UUID, EnumSet<Operation>> perThread = new LinkedHashMap<>();
            for (Link l : uses) perThread.computeIfAbsent(l.source(), k -> EnumSet.noneOf(Operation.class)).add(l.operation());
            switch (n.kind()) {
                case MUTEX -> analyzeMutex(n, perThread, settings, mutexForest, findings);
                case QUEUE -> {
                    if (has(uses, Operation.QUEUE_GET) && !has(uses, Operation.QUEUE_PUT))
                        add(findings, Code.QUEUE_NO_PRODUCER, n.id(), "GET declared, but no PUT is modeled.");
                    if (has(uses, Operation.QUEUE_PUT) && !has(uses, Operation.QUEUE_GET))
                        add(findings, Code.QUEUE_NO_CONSUMER, n.id(), "PUT declared, but no GET is modeled; queue may fill.");
                }
                case SEMAPHORE -> {
                    if (resource instanceof SemaphoreSettings sem && has(uses, Operation.SEM_TAKE)
                            && !has(uses, Operation.SEM_GIVE))
                        add(findings, Code.SEMAPHORE_NO_GIVER, n.id(), sem.initialCount() == 0
                                ? "Initially empty; TAKE has no modeled GIVE."
                                : "Finite initial tokens; TAKE has no modeled replenishment.");
                }
                case EVENT -> analyzeEvent(n, uses, resource, findings);
                case TIMER -> {
                    if (has(uses, Operation.TIMER_STATUS_SYNC) && !has(uses, Operation.TIMER_START))
                        add(findings, Code.TIMER_NO_START, n.id(), "Status synchronization declared with no modeled start.");
                    List<UUID> starters = uses.stream().filter(l -> l.operation() == Operation.TIMER_START)
                            .map(Link::source).distinct().toList();
                    if (starters.size() > 1) findings.add(new Finding(Code.TIMER_MULTIPLE_STARTERS,
                            related(n.id(), starters), "Multiple threads may start/restart the same timer; coordinate ownership."));
                }
                default -> { }
            }
        }
        return new Report(findings, List.of(
                "Static topology screening only; findings are potential risks or missing model evidence, not confirmed runtime faults.",
                "Mutex cycles require overlapping holds and waits to become deadlocks; the diagram specifies neither lock order nor nesting.",
                "Priority inheritance may mitigate inversion; Zephyr scheduler settings, blocking durations, ISR effects and timeouts are not modeled.",
                "Signals, startup actions, queue traffic and resource calls outside the diagram may change results.",
                "An empty findings list does not establish safety, deadlock freedom or schedulability."));
    }
    private static boolean has(List<Link> uses, Operation op) {
        return uses.stream().anyMatch(l -> l.operation() == op);
    }
    private static void add(List<Finding> out, Code code, UUID id, String message) {
        out.add(new Finding(code, List.of(id), message));
    }
    private static List<UUID> related(UUID resource, List<UUID> threads) {
        List<UUID> ids = new ArrayList<>();
        ids.add(resource); ids.addAll(threads);
        return ids;
    }
    private static void analyzeMutex(Node mutex, Map<UUID, EnumSet<Operation>> perThread,
            Map<UUID, ThreadSettings> settings, Map<UUID, List<UUID>> forest, List<Finding> out) {
        List<UUID> lockers = new ArrayList<>();
        for (var e : perThread.entrySet()) {
            UUID thread = e.getKey();
            boolean lock = e.getValue().contains(Operation.MUTEX_LOCK);
            boolean unlock = e.getValue().contains(Operation.MUTEX_UNLOCK);
            if (lock && !unlock) out.add(new Finding(Code.LOCK_WITHOUT_UNLOCK, List.of(mutex.id(), thread),
                    "Lock declared without a matching modeled unlock."));
            if (unlock && !lock) out.add(new Finding(Code.UNLOCK_WITHOUT_LOCK, List.of(mutex.id(), thread),
                    "Unlock declared without a matching modeled acquisition."));
            if (!lock) continue;
            lockers.add(thread);
            List<UUID> path = forestPath(forest, thread, mutex.id());
            if (!path.isEmpty()) {
                // This edge closes an undirected alternating thread/mutex cycle.
                // Keep a spanning forest, so every witness is simple and work is bounded.
                out.add(new Finding(Code.MUTEX_CYCLE, path,
                        "Possible circular-wait topology; verify nested acquisition and consistent lock order."));
            } else {
                forest.computeIfAbsent(thread, k -> new ArrayList<>()).add(mutex.id());
                forest.computeIfAbsent(mutex.id(), k -> new ArrayList<>()).add(thread);
            }
        }
        List<UUID> known = lockers.stream().filter(id -> {
            ThreadSettings t = settings.get(id);
            return t != null && t.priority() >= 0 && t.priority() <= 126;
        }).sorted(Comparator.comparingInt(id -> settings.get(id).priority())).toList();
        if (known.size() < 2) return;
        UUID high = known.get(0), low = known.get(known.size() - 1);
        int hp = settings.get(high).priority(), lp = settings.get(low).priority();
        if (hp == lp) return;
        out.add(new Finding(Code.PRIORITY_CONTENTION, List.of(mutex.id(), high, low),
                "Higher-priority thread may block on a lower-priority mutex holder; inheritance and hold time require review."));
        List<UUID> middle = settings.keySet().stream().filter(id -> {
            int p = settings.get(id).priority();
            return p > hp && p < lp;
        }).sorted(Comparator.comparing(UUID::toString)).toList();
        if (!middle.isEmpty()) {
            List<UUID> evidence = new ArrayList<>(List.of(mutex.id(), high, low));
            evidence.addAll(middle);
            out.add(new Finding(Code.PRIORITY_INVERSION_EXPOSURE, evidence,
                    "Intermediate-priority threads exist; unmitigated inversion is possible if they preempt the holder. Check inheritance configuration."));
        }
    }
    private static List<UUID> forestPath(Map<UUID, List<UUID>> forest, UUID source, UUID target) {
        ArrayDeque<UUID> queue = new ArrayDeque<>();
        Map<UUID, UUID> parent = new HashMap<>();
        parent.put(source, source); queue.add(source);
        while (!queue.isEmpty()) {
            UUID next = queue.remove();
            if (next.equals(target)) {
                List<UUID> path = new ArrayList<>();
                for (UUID n = target; !n.equals(source); n = parent.get(n)) path.add(n);
                path.add(source);
                java.util.Collections.reverse(path);
                return path;
            }
            for (UUID neighbor : forest.getOrDefault(next, List.of())) {
                if (parent.putIfAbsent(neighbor, next) == null) queue.add(neighbor);
            }
        }
        return List.of();
    }
    private static void analyzeEvent(Node n, List<Link> uses, ResourceSettings resource, List<Finding> out) {
        long available = resource instanceof EventSettings event ? event.initialMask() : 0;
        long clears = 0;
        for (Link link : uses) {
            if (link.operation() == Operation.EVENT_POST) available |= link.mask();
            if (link.operation() == Operation.EVENT_CLEAR) clears |= link.mask();
        }
        for (Link link : uses) {
            boolean all = link.operation() == Operation.EVENT_WAIT_ALL;
            if (!all && link.operation() != Operation.EVENT_WAIT_ANY) continue;
            long covered = link.mask() & available;
            if (resource != null && (all ? covered != link.mask() : covered == 0))
                out.add(new Finding(Code.EVENT_UNSATISFIED_MASK, List.of(n.id(), link.source()),
                        "Requested " + (all ? "ALL" : "ANY") + " mask 0x" + Long.toHexString(link.mask())
                        + " is not covered by modeled startup/post bits 0x" + Long.toHexString(available) + "."));
            long overlap = link.mask() & clears;
            if (overlap != 0) out.add(new Finding(Code.EVENT_CLEAR_OVERLAP, List.of(n.id(), link.source()),
                    "Explicit clear overlaps waited bits 0x" + Long.toHexString(overlap) + "; verify timing and consumers."));
        }
    }
}
