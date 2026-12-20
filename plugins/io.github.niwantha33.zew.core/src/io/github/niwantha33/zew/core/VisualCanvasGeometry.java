// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import io.github.niwantha33.zew.core.VisualSystemModel.*;

/** Logical canvas geometry, independent of SWT, device pixels, and model persistence. */
public final class VisualCanvasGeometry {
    public static final int WIDTH = 190, HEIGHT = 84, GRID = 20;
    private static final int MAX = VisualSystemModel.MAX_COORDINATE;
    private VisualCanvasGeometry() {}

    public record Point(int x, int y) {}
    public record Box(UUID id, int x, int y) {}
    public record Route(List<Point> points, boolean obstructed) {
        public Route { points = List.copyOf(points); }
    }
    public record Edge(UUID source, UUID target, List<Link> operations) {
        public Edge { operations = List.copyOf(operations); }
    }
    private record Pair(UUID source, UUID target) {}
    private record Port(Point edge, Point stub) {}

    public static int bound(int p) { return Math.max(0, Math.min(MAX, p)); }
    public static int snap(int p, boolean enabled) {
        return bound(enabled ? Math.round(p / (float)GRID) * GRID : p);
    }
    public static double zoom(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite zoom");
        return Math.max(0.5, Math.min(2.0, value));
    }
    public static int pixel(int logical, double scale) { return (int)Math.round(logical * zoom(scale)); }
    public static int logical(int pixel, double scale) { return (int)Math.round(pixel / zoom(scale)); }

    /** Stable kind-grouped columns; every block fits without overlap at the model limit. */
    public static Map<UUID, Point> layout(VisualSystemModel model) {
        Map<UUID, Point> positions = new LinkedHashMap<>();
        int column = 0;
        for (Kind kind : Kind.values()) {
            var nodes = model.nodes().stream().filter(n -> n.kind() == kind)
                    .sorted(Comparator.comparing(Node::name).thenComparing(n -> n.id().toString())).toList();
            for (int i = 0; i < nodes.size(); i++)
                positions.put(nodes.get(i).id(), new Point(40 + (column + i / 20) * 280, 40 + (i % 20) * 140));
            column += (nodes.size() + 19) / 20;
        }
        return java.util.Collections.unmodifiableMap(positions);
    }

    /** Keep the first free grid-aligned position near the viewport; no piling up blocks. */
    public static Point place(List<Box> boxes, int x, int y) {
        int bx = snap(x, true), by = snap(y, true);
        for (int row = 0; row < 40; row++)
            for (int col = 0; col < 40; col++) {
                int px = bx + col * 220, py = by + row * 120;
                if (px > MAX || py > MAX) continue;
                if (boxes.stream().noneMatch(b -> px < b.x + WIDTH + 12 && px + WIDTH + 12 > b.x
                        && py < b.y + HEIGHT + 12 && py + HEIGHT + 12 > b.y)) return new Point(px, py);
            }
        // Search the whole legal canvas if the current viewport is crowded.
        for (int py = 20; py <= MAX; py += 120)
            for (int px = 20; px <= MAX; px += 220) {
                final int xx = px, yy = py;
                if (boxes.stream().noneMatch(b -> xx < b.x + WIDTH + 12 && xx + WIDTH + 12 > b.x
                        && yy < b.y + HEIGHT + 12 && yy + HEIGHT + 12 > b.y)) return new Point(px, py);
            }
        throw new IllegalArgumentException("No free block position.");
    }

    /** Aggregate same-direction operations, preserving exact operations in the details panel. */
    public static List<Edge> edges(List<Link> links) {
        Map<Pair, List<Link>> groups = new LinkedHashMap<>();
        for (Link link : links) groups.computeIfAbsent(new Pair(link.source(), link.target()), k -> new ArrayList<>()).add(link);
        return groups.entrySet().stream().map(e -> new Edge(e.getKey().source, e.getKey().target, e.getValue())).toList();
    }

    private static Port port(Box b, int side, int offset) {
        return switch (side) {
            case 0 -> new Port(new Point(b.x, b.y + HEIGHT/2 + offset), new Point(b.x - 18, b.y + HEIGHT/2 + offset));
            case 1 -> new Port(new Point(b.x + WIDTH, b.y + HEIGHT/2 + offset), new Point(b.x + WIDTH + 18, b.y + HEIGHT/2 + offset));
            case 2 -> new Port(new Point(b.x + WIDTH/2 + offset, b.y), new Point(b.x + WIDTH/2 + offset, b.y - 18));
            default -> new Port(new Point(b.x + WIDTH/2 + offset, b.y + HEIGHT), new Point(b.x + WIDTH/2 + offset, b.y + HEIGHT + 18));
        };
    }
    private static boolean intersects(Point a, Point b, Box box) {
        int x0 = box.x, x1 = box.x + WIDTH, y0 = box.y, y1 = box.y + HEIGHT;
        if (a.x == b.x) return a.x > x0 && a.x < x1 && Math.max(a.y,b.y) > y0 && Math.min(a.y,b.y) < y1;
        if (a.y == b.y) return a.y > y0 && a.y < y1 && Math.max(a.x,b.x) > x0 && Math.min(a.x,b.x) < x1;
        throw new IllegalArgumentException("Nonorthogonal segment");
    }
    private static List<Point> simplify(List<Point> input) {
        List<Point> result = new ArrayList<>();
        for (Point p : input) {
            if (!result.isEmpty() && result.getLast().equals(p)) continue;
            if (result.size() >= 2) {
                Point a = result.get(result.size()-2), b = result.getLast();
                if ((a.x == b.x && b.x == p.x && (long)(b.y-a.y)*(p.y-b.y) >= 0)
                        || (a.y == b.y && b.y == p.y && (long)(b.x-a.x)*(p.x-b.x) >= 0))
                    result.removeLast();
            }
            result.add(p);
        }
        return result;
    }
    /** Bounded orthogonal routing. Prefer clear short routes; mark obstructed fallbacks explicitly. */
    public static Route route(Box a, Box b, List<Box> boxes) {
        long best = Long.MAX_VALUE;
        Route chosen = null;
        int offset = a.id.toString().compareTo(b.id.toString()) < 0 ? -7 : 7;
        int left = Math.max(0, Math.min(a.x,b.x) - 30), right = Math.max(a.x,b.x) + WIDTH + 30;
        int top = Math.max(0, Math.min(a.y,b.y) - 30), bottom = Math.max(a.y,b.y) + HEIGHT + 30;
        // Include outer corridors of the complete scene, bounded by the model dimensions.
        for (Box box : boxes) {
            left = Math.min(left, Math.max(0, box.x - 18)); right = Math.max(right, box.x + WIDTH + 18);
            top = Math.min(top, Math.max(0, box.y - 18)); bottom = Math.max(bottom, box.y + HEIGHT + 18);
        }
        for (int sa = 0; sa < 4; sa++) for (int sb = 0; sb < 4; sb++) {
            Port p = port(a, sa, offset), q = port(b, sb, offset);
            if (p.stub.x < 0 || p.stub.y < 0 || q.stub.x < 0 || q.stub.y < 0) continue;
            Point u = p.stub, v = q.stub;
            List<List<Point>> candidates = new ArrayList<>();
            candidates.add(List.of(u, new Point(u.x,v.y), v));
            candidates.add(List.of(u, new Point(v.x,u.y), v));
            for (int x : new int[]{(u.x+v.x)/2,left,right})
                candidates.add(List.of(u,new Point(x,u.y),new Point(x,v.y),v));
            for (int y : new int[]{(u.y+v.y)/2,top,bottom})
                candidates.add(List.of(u,new Point(u.x,y),new Point(v.x,y),v));
            for (var candidate : candidates) {
                List<Point> raw = new ArrayList<>();
                raw.add(p.edge); raw.addAll(candidate); raw.add(q.edge);
                List<Point> points = simplify(raw);
                long score = points.size() * 14L;
                for (int i = 1; i < points.size(); i++) {
                    Point f = points.get(i-1), t = points.get(i);
                    score += Math.abs(t.x-f.x) + Math.abs(t.y-f.y);
                }
                if (score >= best) continue;
                boolean blocked = false;
                for (int i = 1; i < points.size() && score < best; i++) {
                    Point f = points.get(i-1), t = points.get(i);
                    for (Box box : boxes) if (intersects(f,t,box)) {
                        blocked = true;
                        score += 1_000_000L;
                        if (score >= best) break;
                    }
                }
                if (score < best) { best = score; chosen = new Route(points, blocked); }
            }
        }
        if (chosen == null) throw new IllegalArgumentException("Cannot route edge");
        return chosen;
    }
}
