// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.routing;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MapFileRouterTest {
    private static final long MB = 1024L * 1024L;

    @Test
    public void emptyGraphFitsWhenATileStillFits() {
        assertTrue(MapFileRouter.fitsHeap(20 * MB, 0L, 40 * MB));
        assertFalse(MapFileRouter.fitsHeap(35 * MB, 0L, 40 * MB));
    }

    @Test
    public void roadPointsReserveRoomForTheGraph() {
        // A 48 MB heap (budget about 40 MB) with 20 MB in use: Tokyo at 4 km reads about
        // 150,000 road points, which no longer fits; 30,000 still does.
        long budget = (long) (48 * MB * 0.85);
        assertTrue(MapFileRouter.fitsHeap(20 * MB, 30000L, budget));
        assertFalse(MapFileRouter.fitsHeap(20 * MB, 150000L, budget));
    }

    @Test
    public void largeHeapTakesTokyoAtTenKilometres() {
        // largeHeap 128 MB with 30 MB in use: 250,000 road points fit.
        long budget = (long) (128 * MB * 0.85);
        assertTrue(MapFileRouter.fitsHeap(30 * MB, 250000L, budget));
    }
}
