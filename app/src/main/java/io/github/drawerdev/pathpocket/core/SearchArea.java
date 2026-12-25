// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.ArrayList;
import java.util.List;

/**
 * The blocks a word search reads: 4x4 tiles of zoom 14 (one tile of zoom 12), ring by ring around
 * the centre, inside the map's bounds.
 */
public final class SearchArea {

    public static final double MAX_RADIUS_METERS = 300000.0;
    private static final double EARTH_CIRCUMFERENCE_METERS = 40075016.686;

    private SearchArea() {
    }

    /** The number of rings around the centre block that reaches {@link #MAX_RADIUS_METERS}. */
    public static int maxRing(double centerLat) {
        double cosLat = Math.max(0.2, Math.cos(Math.toRadians(centerLat)));
        return (int) Math.ceil(MAX_RADIUS_METERS / (EARTH_CIRCUMFERENCE_METERS * cosLat / (1 << 12)));
    }

    /** Blocks {x, y} at exactly {@code ring} steps from the centre block and inside the bounds. */
    public static List<int[]> ringBlocks(int centerX, int centerY, int ring,
            int minX, int maxX, int minY, int maxY) {
        List<int[]> blocks = new ArrayList<int[]>();
        for (int y = Math.max(minY, centerY - ring); y <= Math.min(maxY, centerY + ring); y++) {
            boolean edgeRow = Math.abs(y - centerY) == ring;
            int step = edgeRow || ring == 0 ? 1 : 2 * ring;
            for (int x = centerX - ring; x <= centerX + ring; x += step) {
                if (x >= minX && x <= maxX) {
                    blocks.add(new int[] { x, y });
                }
            }
        }
        return blocks;
    }

    /** The zoom 17 tiles {left, top, right, bottom} covered by a block. */
    public static int[] detailTiles(int blockX, int blockY) {
        return new int[] { blockX << 5, blockY << 5, (blockX << 5) + 31, (blockY << 5) + 31 };
    }
}
