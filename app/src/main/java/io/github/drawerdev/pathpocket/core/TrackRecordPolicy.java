// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/**
 * Which fixes go into a recorded GPX track, the same during navigation and in the standalone
 * recorder. Pure Java.
 */
public final class TrackRecordPolicy {
    /** The first point may be rough: a start, even an approximate one, is better than none. */
    public static final float FIRST_POINT_MAX_ACCURACY_M = 120f;
    /** Later points must be fairly sharp, or the line zigzags. */
    public static final float POINT_MAX_ACCURACY_M = 80f;
    /** Movement below this is jitter, not walking. */
    public static final double MIN_STEP_M = 5.0;

    private TrackRecordPolicy() {
    }

    /**
     * @param firstPoint no point recorded yet
     * @param accM       accuracy of the fix
     * @param stepM      distance from the last recorded point (ignored for the first)
     */
    public static boolean shouldRecord(boolean firstPoint, float accM, double stepM) {
        if (firstPoint) {
            return accM <= FIRST_POINT_MAX_ACCURACY_M;
        }
        return accM <= POINT_MAX_ACCURACY_M && !Double.isNaN(stepM) && stepM >= MIN_STEP_M;
    }
}
