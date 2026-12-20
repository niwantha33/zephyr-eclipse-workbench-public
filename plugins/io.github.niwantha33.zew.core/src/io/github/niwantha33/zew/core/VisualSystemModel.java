// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Versioned, toolkit-independent system architecture. All coordinates are logical pixels. */
public final class VisualSystemModel {
    public static final String LEGACY_HEADER = "ZEW-SYSTEM\t1";
    public static final String THREAD_HEADER = "ZEW-SYSTEM\t2";
    public static final String RESOURCE_HEADER = "ZEW-SYSTEM\t3";
    public static final String BEHAVIOR_HEADER = "ZEW-SYSTEM\t4";
    public static final String HEADER = "ZEW-SYSTEM\t5";
    public static final int MAX_NODES = 256, MAX_LINKS = 1024, MAX_COORDINATE = 8000;
    public static final int MAX_TEXT = 1024 * 1024;
    public enum Kind { THREAD, QUEUE, MUTEX, SEMAPHORE, EVENT, TIMER, COMPONENT }
    public enum Activation { PERIODIC, SPORADIC, APERIODIC }

    /** Design inputs, not measured runtime evidence. Zero timing means unspecified. */
    public record ThreadSettings(int priority, Activation activation, long intervalUs,
            long deadlineUs, long wcetUs, int stackBytes) {
        public ThreadSettings {
            Objects.requireNonNull(activation);
            if (intervalUs < 0 || deadlineUs < 0 || wcetUs < 0)
                throw new IllegalArgumentException("Timing values cannot be negative.");
            if (activation == Activation.APERIODIC && intervalUs != 0)
                throw new IllegalArgumentException("Aperiodic threads must have no release interval.");
            if (activation != Activation.APERIODIC && intervalUs == 0)
                throw new IllegalArgumentException("Periodic/sporadic threads require a positive interval.");
            if (stackBytes <= 0) throw new IllegalArgumentException("Stack size must be positive.");
        }
        public List<String> warnings() {
            List<String> result = new ArrayList<>();
            if (deadlineUs == 0) result.add("Deadline unspecified.");
            if (wcetUs == 0) result.add("WCET unspecified.");
            if (deadlineUs > 0 && wcetUs > deadlineUs) result.add("WCET exceeds deadline.");
            if (intervalUs > 0 && wcetUs > intervalUs) result.add("WCET exceeds release interval.");
            return List.copyOf(result);
        }
    }
    public record Node(UUID id, Kind kind, String name, int x, int y) {
        public Node {
            Objects.requireNonNull(id);
            Objects.requireNonNull(kind);
            if (name == null || name.isBlank() || name.length() > 80
                    || name.codePoints().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("Enter a name of 1–80 printable characters.");
            if (x < 0 || y < 0 || x > MAX_COORDINATE || y > MAX_COORDINATE)
                throw new IllegalArgumentException("Node is outside the design area.");
        }
    }
    public static final long UINT32_MAX = 0xffff_ffffL;
    public sealed interface ResourceSettings permits QueueSettings, MutexSettings,
            SemaphoreSettings, EventSettings, TimerSettings {
        Kind kind();
        String description();
    }
    public record QueueSettings(int messageBytes, int capacity, int alignment) implements ResourceSettings {
        public QueueSettings {
            if (messageBytes <= 0 || capacity <= 0 || (long) messageBytes * capacity > Integer.MAX_VALUE)
                throw new IllegalArgumentException("Queue size/count must be positive; buffer must fit a signed 32-bit size.");
            if (alignment <= 0 || (alignment & (alignment - 1)) != 0)
                throw new IllegalArgumentException("Queue alignment must be a positive power of two.");
        }
        public Kind kind() { return Kind.QUEUE; }
        public String description() { return messageBytes + " B × " + capacity + " messages; alignment "
                + alignment + " B; buffer " + ((long) messageBytes * capacity) + " B"; }
    }
    public record MutexSettings() implements ResourceSettings {
        public Kind kind() { return Kind.MUTEX; }
        public String description() { return "Zephyr mutex; initially unlocked"; }
    }
    public record SemaphoreSettings(long initialCount, long limit) implements ResourceSettings {
        public SemaphoreSettings {
            if (limit < 1 || limit > UINT32_MAX || initialCount < 0 || initialCount > limit)
                throw new IllegalArgumentException("Semaphore requires 0 ≤ initial count ≤ limit ≤ UINT32_MAX, limit > 0.");
        }
        public Kind kind() { return Kind.SEMAPHORE; }
        public String description() { return "Initial count " + initialCount + "; limit " + limit; }
    }
    public record EventSettings(long initialMask) implements ResourceSettings {
        public EventSettings { checkMask(initialMask, true); }
        public Kind kind() { return Kind.EVENT; }
        public String description() { return "Requested startup bits: 0x" + Long.toHexString(initialMask); }
    }
    public record TimerSettings(long delayUs, long periodUs) implements ResourceSettings {
        public TimerSettings {
            if (delayUs <= 0 || periodUs < 0)
                throw new IllegalArgumentException("Timer delay must be positive; period must be nonnegative.");
        }
        public Kind kind() { return Kind.TIMER; }
        public String description() { return "Delay " + delayUs + " µs; "
                + (periodUs == 0 ? "one-shot" : "period " + periodUs + " µs"); }
    }
    private static void checkMask(long mask, boolean allowZero) {
        if (mask < (allowZero ? 0 : 1) || mask > UINT32_MAX)
            throw new IllegalArgumentException("Event mask must fit 32 bits" + (allowZero ? "." : " and be nonzero."));
    }
    public enum Operation {
        GENERIC(null), QUEUE_PUT(Kind.QUEUE), QUEUE_GET(Kind.QUEUE),
        MUTEX_LOCK(Kind.MUTEX), MUTEX_UNLOCK(Kind.MUTEX),
        SEM_TAKE(Kind.SEMAPHORE), SEM_GIVE(Kind.SEMAPHORE),
        EVENT_POST(Kind.EVENT), EVENT_WAIT_ANY(Kind.EVENT), EVENT_WAIT_ALL(Kind.EVENT), EVENT_CLEAR(Kind.EVENT),
        TIMER_START(Kind.TIMER), TIMER_STOP(Kind.TIMER), TIMER_STATUS_SYNC(Kind.TIMER);
        private final Kind resource;
        Operation(Kind resource) { this.resource = resource; }
        public boolean needsMask() { return resource == Kind.EVENT; }
        public boolean supports(Kind source, Kind target) {
            return this == GENERIC || (source == Kind.THREAD && target == resource);
        }
    }
    public static boolean isResource(Kind kind) { return kind != Kind.THREAD && kind != Kind.COMPONENT; }
    public record Link(UUID source, UUID target, Operation operation, long mask) {
        public Link(UUID source, UUID target) { this(source, target, Operation.GENERIC, 0); }
        public Link {
            Objects.requireNonNull(source);
            Objects.requireNonNull(target);
            Objects.requireNonNull(operation);
            if (operation.needsMask()) checkMask(mask, false);
            else if (mask != 0) throw new IllegalArgumentException("Only event operations accept a mask.");
            if (source.equals(target)) throw new IllegalArgumentException("Cannot link a block to itself.");
        }
    }
    private final List<Node> nodes = new ArrayList<>();
    private final List<Link> links = new ArrayList<>();
    private final Map<UUID, ThreadSettings> threads = new LinkedHashMap<>();
    private final Map<UUID, ResourceSettings> resources = new LinkedHashMap<>();
    private final VisualBehaviorModel behavior = new VisualBehaviorModel(this);
    /** Historical lexical source evidence; not a live reference or proof of compiled behavior. */
    public record SourceEvidence(String path, int line, String sha256, String observation) {
        public SourceEvidence {
            if (path == null || path.isBlank() || path.length() > 256 || path.codePoints().anyMatch(Character::isISOControl)
                    || line < 1 || sha256 == null || !sha256.matches("[0-9a-f]{64}")
                    || observation == null || observation.isBlank() || observation.length() > 256
                    || observation.codePoints().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("Invalid source evidence.");
        }
    }
    private final Map<UUID, SourceEvidence> sourceEvidence = new LinkedHashMap<>();
    public Optional<SourceEvidence> sourceEvidence(UUID id) {
        node(id);
        return Optional.ofNullable(sourceEvidence.get(id));
    }
    public void recordSourceEvidence(UUID id, SourceEvidence evidence) {
        node(id);
        if (sourceEvidence.putIfAbsent(id, Objects.requireNonNull(evidence)) != null)
            throw new IllegalArgumentException("Source evidence already exists.");
    }

    public VisualBehaviorModel behavior() { return behavior; }

    public Optional<ResourceSettings> resourceSettings(UUID id) {
        if (!isResource(node(id).kind())) throw new IllegalArgumentException("Not a resource block.");
        return Optional.ofNullable(resources.get(id));
    }
    public void configureResource(UUID id, ResourceSettings settings) {
        if (node(id).kind() != Objects.requireNonNull(settings).kind())
            throw new IllegalArgumentException("Resource settings do not match block kind.");
        resources.put(id, settings);
    }
    public void clearResourceSettings(UUID id) {
        resourceSettings(id);
        resources.remove(id);
    }

    public Optional<ThreadSettings> threadSettings(UUID id) {
        requireThread(id);
        return Optional.ofNullable(threads.get(id));
    }
    public void configureThread(UUID id, ThreadSettings settings) {
        requireThread(id);
        threads.put(id, Objects.requireNonNull(settings));
    }
    public void clearThreadSettings(UUID id) {
        requireThread(id);
        threads.remove(id);
    }
    private void requireThread(UUID id) {
        if (node(id).kind() != Kind.THREAD)
            throw new IllegalArgumentException("Thread settings require a thread block.");
    }

    public List<Node> nodes() { return List.copyOf(nodes); }
    public List<Link> links() { return List.copyOf(links); }
    public Node node(UUID id) {
        return nodes.stream().filter(n -> n.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown block."));
    }
    public Node add(Kind kind, String name, int x, int y) {
        Node n = new Node(UUID.randomUUID(), kind, name, x, y);
        insert(n);
        return n;
    }
    private void insert(Node node) {
        if (nodes.size() >= MAX_NODES || nodes.stream().anyMatch(n -> n.id().equals(node.id())))
            throw new IllegalArgumentException("Duplicate block ID or block limit reached.");
        nodes.add(node);
    }
    public void move(UUID id, int x, int y) {
        Node n = node(id);
        replace(new Node(id, n.kind(), n.name(), x, y));
    }
    public void rename(UUID id, String name) {
        Node n = node(id);
        replace(new Node(id, n.kind(), name, n.x(), n.y()));
    }
    private void replace(Node n) {
        for (int i = 0; i < nodes.size(); i++)
            if (nodes.get(i).id().equals(n.id())) { nodes.set(i, n); return; }
        throw new IllegalArgumentException("Unknown block.");
    }
    public void remove(UUID id) {
        node(id);
        nodes.removeIf(n -> n.id().equals(id));
        threads.remove(id);
        resources.remove(id);
        sourceEvidence.remove(id);
        behavior.removeNode(id);
        links.removeIf(l -> l.source().equals(id) || l.target().equals(id));
    }
    public void connect(UUID source, UUID target) {
        connect(new Link(source, target));
    }
    public void connect(Link link) {
        Kind source = node(link.source()).kind(), target = node(link.target()).kind();
        if (!link.operation().supports(source, target))
            throw new IllegalArgumentException("Operation requires a thread source and matching resource target.");
        if (links.contains(link)) throw new IllegalArgumentException("Connection already exists.");
        if (links.size() >= MAX_LINKS) throw new IllegalArgumentException("Connection limit reached.");
        links.add(link);
    }
    public void disconnect(UUID source, UUID target) {
        disconnect(new Link(source, target));
    }
    public void disconnect(Link link) {
        if (!links.remove(link))
            throw new IllegalArgumentException("Unknown connection.");
    }
    public String serialize() {
        StringBuilder out = new StringBuilder(HEADER).append('\n');
        for (Node n : nodes) out.append("N\t").append(n.id()).append('\t').append(n.kind())
                .append('\t').append(n.x()).append('\t').append(n.y()).append('\t')
                .append(n.name()).append('\n');
        for (Node n : nodes) {
            ThreadSettings t = threads.get(n.id());
            if (t != null) out.append("T\t").append(n.id()).append('\t').append(t.priority())
                    .append('\t').append(t.activation()).append('\t').append(t.intervalUs())
                    .append('\t').append(t.deadlineUs()).append('\t').append(t.wcetUs())
                    .append('\t').append(t.stackBytes()).append('\n');
        }
        for (Node n : nodes) {
            ResourceSettings resource = resources.get(n.id());
            if (resource == null) continue;
            out.append("R\t").append(n.id()).append('\t').append(resource.kind());
            switch (resource) {
                case QueueSettings q -> out.append('\t').append(q.messageBytes()).append('\t')
                        .append(q.capacity()).append('\t').append(q.alignment());
                case MutexSettings m -> { }
                case SemaphoreSettings sem -> out.append('\t').append(sem.initialCount()).append('\t').append(sem.limit());
                case EventSettings event -> out.append('\t').append(event.initialMask());
                case TimerSettings timer -> out.append('\t').append(timer.delayUs()).append('\t').append(timer.periodUs());
            }
            out.append('\n');
        }
        for (Link l : links) out.append("L\t").append(l.source()).append('\t')
                .append(l.target()).append('\t').append(l.operation()).append('\t').append(l.mask()).append('\n');
        behavior.appendRecords(out);
        for (Node n : nodes) {
            SourceEvidence e = sourceEvidence.get(n.id());
            if (e != null) out.append("P\t").append(n.id()).append('\t').append(e.path())
                    .append('\t').append(e.line()).append('\t').append(e.sha256())
                    .append('\t').append(e.observation()).append('\n');
        }
        return out.toString();
    }
    private static ResourceSettings parseResource(String[] f) {
        Kind kind = Kind.valueOf(f[2]);
        int expected = switch (kind) {
            case QUEUE -> 6;
            case MUTEX -> 3;
            case SEMAPHORE, TIMER -> 5;
            case EVENT -> 4;
            default -> throw new IllegalArgumentException("Not a resource kind.");
        };
        if (f.length != expected) throw new IllegalArgumentException("Invalid resource record length.");
        return switch (kind) {
            case QUEUE -> new QueueSettings(Integer.parseInt(f[3]), Integer.parseInt(f[4]), Integer.parseInt(f[5]));
            case MUTEX -> new MutexSettings();
            case SEMAPHORE -> new SemaphoreSettings(Long.parseLong(f[3]), Long.parseLong(f[4]));
            case EVENT -> new EventSettings(Long.parseLong(f[3]));
            case TIMER -> new TimerSettings(Long.parseLong(f[3]), Long.parseLong(f[4]));
            default -> throw new IllegalArgumentException("Not a resource kind.");
        };
    }
    public static VisualSystemModel parse(String text) {
        Objects.requireNonNull(text);
        if (text.length() > MAX_TEXT) throw new IllegalArgumentException("Design is too large.");
        String[] lines = text.split("\\r?\\n", -1);
        boolean legacy = LEGACY_HEADER.equals(lines[0]);
        boolean current = HEADER.equals(lines[0]);
        boolean hasBehavior = current || BEHAVIOR_HEADER.equals(lines[0]);
        boolean typed = hasBehavior || RESOURCE_HEADER.equals(lines[0]);
        if (!legacy && !THREAD_HEADER.equals(lines[0]) && !typed)
            throw new IllegalArgumentException("Unsupported system design format.");
        VisualSystemModel model = new VisualSystemModel();
        List<Link> pending = new ArrayList<>();
        Set<Link> seen = new HashSet<>();
        Map<UUID, ThreadSettings> pendingThreads = new LinkedHashMap<>();
        Map<UUID, ResourceSettings> pendingResources = new LinkedHashMap<>();
        List<String[]> pendingBehavior = new ArrayList<>();
        Map<UUID, SourceEvidence> pendingEvidence = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            if (i == lines.length - 1 && lines[i].isEmpty()) continue;
            String[] fields = lines[i].split("\\t", -1);
            try {
                if (fields.length == 6 && fields[0].equals("N")) {
                    model.insert(new Node(UUID.fromString(fields[1]), Kind.valueOf(fields[2]),
                            fields[5], Integer.parseInt(fields[3]), Integer.parseInt(fields[4])));
                } else if (!legacy && fields.length == 8 && fields[0].equals("T")) {
                    UUID id = UUID.fromString(fields[1]);
                    ThreadSettings settings = new ThreadSettings(Integer.parseInt(fields[2]),
                            Activation.valueOf(fields[3]), Long.parseLong(fields[4]),
                            Long.parseLong(fields[5]), Long.parseLong(fields[6]), Integer.parseInt(fields[7]));
                    if (pendingThreads.size() >= MAX_NODES || pendingThreads.putIfAbsent(id, settings) != null)
                        throw new IllegalArgumentException("Duplicate or excessive thread settings.");
                } else if (typed && fields.length >= 3 && fields[0].equals("R")) {
                    UUID id = UUID.fromString(fields[1]);
                    ResourceSettings settings = parseResource(fields);
                    if (pendingResources.size() >= MAX_NODES || pendingResources.putIfAbsent(id, settings) != null)
                        throw new IllegalArgumentException("Duplicate or excessive resource settings.");
                } else if (current && fields.length == 6 && fields[0].equals("P")) {
                    UUID id = UUID.fromString(fields[1]);
                    SourceEvidence evidence = new SourceEvidence(fields[2], Integer.parseInt(fields[3]), fields[4], fields[5]);
                    if (pendingEvidence.size() >= MAX_NODES || pendingEvidence.putIfAbsent(id, evidence) != null)
                        throw new IllegalArgumentException("Duplicate or excessive source evidence.");
                } else if (hasBehavior && fields.length == 5 && (fields[0].equals("S") || fields[0].equals("X") || fields[0].equals("M"))) {
                    if (pendingBehavior.size() >= VisualBehaviorModel.MAX_STATES + VisualBehaviorModel.MAX_TRANSITIONS + VisualBehaviorModel.MAX_MESSAGES)
                        throw new IllegalArgumentException("Behavior record limit reached.");
                    pendingBehavior.add(fields);
                } else if (fields[0].equals("L") && (typed ? fields.length == 5 : fields.length == 3)) {
                    UUID source = UUID.fromString(fields[1]), target = UUID.fromString(fields[2]);
                    Link l = typed ? new Link(source, target, Operation.valueOf(fields[3]), Long.parseLong(fields[4]))
                            : new Link(source, target);
                    if (pending.size() >= MAX_LINKS || !seen.add(l))
                        throw new IllegalArgumentException("Duplicate or excessive links.");
                    pending.add(l);
                } else throw new IllegalArgumentException("Invalid record.");
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Design line " + (i + 1) + ": " + ex.getMessage(), ex);
            }
        }
        pendingThreads.forEach(model::configureThread);
        pendingResources.forEach(model::configureResource);
        for (Link l : pending) model.connect(l);
        model.behavior.loadRecords(pendingBehavior);
        pendingEvidence.forEach(model::recordSourceEvidence);
        return model;
    }
}
