// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualCanvasGeometry;
import io.github.niwantha33.zew.core.VisualCanvasGeometry.*;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class VisualCanvasGeometryTest {
    @Test public void zoomAndGridKeepLogicalCoordinatesBounded() {
        assertEquals(0.5, VisualCanvasGeometry.zoom(0.1), 0.0);
        assertEquals(2.0, VisualCanvasGeometry.zoom(3), 0.0);
        for (double zoom : new double[]{0.5, 0.8, 1, 1.25, 2})
            for (int coordinate : new int[]{0, 1, 20, 195, 4000, 8000})
                assertTrue(Math.abs(coordinate - VisualCanvasGeometry.logical(
                        VisualCanvasGeometry.pixel(coordinate, zoom), zoom)) <= 1);
        assertEquals(40, VisualCanvasGeometry.snap(49, true));
        assertEquals(60, VisualCanvasGeometry.snap(51, true));
        assertEquals(49, VisualCanvasGeometry.snap(49, false));
        assertEquals(8000, VisualCanvasGeometry.snap(9000, true));
        assertEquals(0, VisualCanvasGeometry.snap(-10, true));
        assertThrows(IllegalArgumentException.class, () -> VisualCanvasGeometry.zoom(Double.NaN));
    }

    @Test public void maximumLayoutIsDeterministicNonoverlappingAndReadOnly() {
        var model = new VisualSystemModel();
        for (int i = 0; i < VisualSystemModel.MAX_NODES; i++)
            model.add(Kind.values()[i % Kind.values().length], "Block " + i, 0, 0);
        String original = model.serialize();
        var layout = VisualCanvasGeometry.layout(model);
        assertEquals(VisualSystemModel.MAX_NODES, layout.size());
        assertEquals(layout, VisualCanvasGeometry.layout(VisualSystemModel.parse(original)));
        assertEquals(original, model.serialize());
        var points = new ArrayList<>(layout.values());
        for (int i = 0; i < points.size(); i++) {
            Point a = points.get(i);
            assertTrue(a.x() >= 0 && a.y() >= 0 && a.x() <= 8000 && a.y() <= 8000);
            for (int j = i+1; j < points.size(); j++) {
                Point b = points.get(j);
                assertTrue(Math.abs(a.x()-b.x()) >= VisualCanvasGeometry.WIDTH
                        || Math.abs(a.y()-b.y()) >= VisualCanvasGeometry.HEIGHT);
            }
        }
    }

    @Test public void automaticPlacementAvoidsExistingBlock() {
        var existing = new Box(UUID.randomUUID(), 40, 40);
        var placed = VisualCanvasGeometry.place(List.of(existing), 40, 40);
        assertTrue(Math.abs(placed.x()-40) >= VisualCanvasGeometry.WIDTH
                || Math.abs(placed.y()-40) >= VisualCanvasGeometry.HEIGHT);
        var boundary = VisualCanvasGeometry.place(List.of(new Box(UUID.randomUUID(),8000,8000)),8000,8000);
        assertTrue(boundary.x() <= 8000 && boundary.y() <= 8000);
    }

    @Test public void orthogonalRouteAvoidsIntermediateBlock() {
        var a = new Box(UUID.randomUUID(),40,100);
        var b = new Box(UUID.randomUUID(),800,100);
        var obstacle = new Box(UUID.randomUUID(),400,100);
        var boxes = List.of(a,b,obstacle);
        var route = VisualCanvasGeometry.route(a,b,boxes);
        assertFalse(route.obstructed());
        assertEquals(route, VisualCanvasGeometry.route(a,b,boxes));
        assertTrue(route.points().size() >= 3);
        for (int i = 1; i < route.points().size(); i++) {
            Point x = route.points().get(i-1), y = route.points().get(i);
            assertTrue(x.x() == y.x() || x.y() == y.y());
            if (x.x() == y.x() && x.x() > obstacle.x()
                    && x.x() < obstacle.x() + VisualCanvasGeometry.WIDTH)
                assertTrue(Math.max(x.y(),y.y()) <= obstacle.y()
                        || Math.min(x.y(),y.y()) >= obstacle.y() + VisualCanvasGeometry.HEIGHT);
            if (x.y() == y.y() && x.y() > obstacle.y()
                    && x.y() < obstacle.y() + VisualCanvasGeometry.HEIGHT)
                assertTrue(Math.max(x.x(),y.x()) <= obstacle.x()
                        || Math.min(x.x(),y.x()) >= obstacle.x() + VisualCanvasGeometry.WIDTH);
        }
    }

    @Test public void parallelOperationsAreAggregatedWithoutChangingDirectionOrMasks() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var links = List.of(new Link(a,b,Operation.EVENT_POST,1),
                new Link(a,b,Operation.EVENT_POST,2), new Link(b,a));
        var edges = VisualCanvasGeometry.edges(links);
        assertEquals(2,edges.size());
        assertEquals(links.subList(0,2),edges.getFirst().operations());
        assertEquals(List.of(links.getLast()),edges.getLast().operations());
    }
}
