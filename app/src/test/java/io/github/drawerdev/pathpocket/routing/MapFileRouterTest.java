// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.routing;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MapFileRouterTest {
    private static final long MB = 1024L * 1024L;

    @Test
    public void onlyDistancesOverTheLimitAreTooFar() {
        // One degree of latitude is about 111.2 km: 0.22 is about 24.5 km, 0.23 about 25.6 km.
        assertFalse(MapFileRouter.isTooFar(35.0, 139.0, 35.22, 139.0));
        assertTrue(MapFileRouter.isTooFar(35.0, 139.0, 35.23, 139.0));
        assertFalse(MapFileRouter.isTooFar(35.0, 139.0, Double.NaN, 139.0));
    }

    @Test
    public void emptyGraphFitsWhenATileStillFits() {
        assertTrue(MapFileRouter.fitsHeap(20 * MB, 0L, 40 * MB));
        assertFalse(MapFileRouter.fitsHeap(35 * MB, 0L, 40 * MB));
    }

    @Test
    public void roadPointsReserveRoomForTheGraph() {
        // A 48 MB heap (budget about 40.8 MB) with 20 MB in use and 8 MB tile reserve leaves
        // ~12.8 MB for the graph: at 50 bytes/point, 150,000 points (~7.5 MB) fit, while
        // 300,000 points (~15 MB) exceed the budget.
        long budget = (long) (48 * MB * 0.85);
        assertTrue(MapFileRouter.fitsHeap(20 * MB, 150000L, budget));
        assertFalse(MapFileRouter.fitsHeap(20 * MB, 300000L, budget));
    }

    @Test
    public void largeHeapTakesFarRoutesAcrossTokyo() {
        // largeHeap 128 MB (budget ~108.8 MB) with 30 MB in use: 500,000 road points (~25 MB
        // graph, covering ~14 km across central Tokyo) fit with room to spare.
        long budget = (long) (128 * MB * 0.85);
        assertTrue(MapFileRouter.fitsHeap(30 * MB, 500000L, budget));
    }
}
