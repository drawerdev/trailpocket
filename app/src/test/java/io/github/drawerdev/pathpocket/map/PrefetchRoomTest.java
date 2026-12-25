// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.map;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PrefetchRoomTest {

    @Test
    public void visibleAndPrefetchedTilesFitInTheCache() {
        assertEquals(42, MapCanvasController.prefetchRoom(78, 36));
        assertEquals(1, MapCanvasController.prefetchRoom(37, 36));
    }

    @Test
    public void nothingIsPrefetchedWhenTheScreenFillsTheCache() {
        assertEquals(0, MapCanvasController.prefetchRoom(36, 36));
        assertEquals(0, MapCanvasController.prefetchRoom(24, 36));
    }
}
