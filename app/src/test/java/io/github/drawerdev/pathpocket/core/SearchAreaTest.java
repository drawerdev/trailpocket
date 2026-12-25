// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SearchAreaTest {

    @Test
    public void rings_coverTheSquareOnce() {
        Set<String> seen = new HashSet<String>();
        int total = 0;
        for (int ring = 0; ring <= 3; ring++) {
            for (int[] b : SearchArea.ringBlocks(10, 10, ring, 0, 100, 0, 100)) {
                seen.add(b[0] + "," + b[1]);
                total++;
            }
        }
        assertEquals(49, total);
        assertEquals(49, seen.size());
    }

    @Test
    public void rings_stayInsideTheBounds() {
        List<int[]> blocks = SearchArea.ringBlocks(0, 0, 2, 0, 1, 0, 100);
        assertEquals(2, blocks.size());
        for (int[] b : blocks) {
            assertEquals(2, b[1]);
        }
        assertTrue(SearchArea.ringBlocks(0, 0, 1, 5, 6, 5, 6).isEmpty());
    }

    @Test
    public void maxRing_reachesThreeHundredKilometres() {
        // A block is about 7.9 km wide at Tokyo and 9.8 km at the equator.
        assertEquals(38, SearchArea.maxRing(35.68));
        assertEquals(31, SearchArea.maxRing(0.0));
    }

    @Test
    public void detailTiles_fillTheBlock() {
        assertArrayEquals(new int[] { 64, 96, 95, 127 }, SearchArea.detailTiles(2, 3));
    }
}
