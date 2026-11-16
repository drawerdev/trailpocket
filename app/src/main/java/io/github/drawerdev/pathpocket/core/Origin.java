// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/**
 * Where search, distances and routes start from, decided in one place. Pure Java; times are
 * monotonic milliseconds (elapsedRealtime).
 *
 * <p>Order: the anchor ("search from here"); the map center while the user moves the map by hand;
 * the held fix (current, hand-set or old); else the map center. An old fix is still used (the
 * phone may have lain indoors in the same place), but its kind says it is old, so the screen can
 * say so instead of "your location".
 */
public final class Origin {
    /** The anchor the user set ("search from here"). */
    public static final int ANCHOR = 0;
    /** A device fix at most {@link LocationFreshness#STALE_AFTER_MS} old. */
    public static final int CURRENT = 1;
    /** A position the user set by hand ("I am here"). */
    public static final int MANUAL = 2;
    /** A device fix older than that, or of unknown age. */
    public static final int OLD = 3;
    /** The map center: the user moves the map by hand, or no position is known. */
    public static final int MAP_CENTER = 4;
    /** Nothing to start from (no position and no map). */
    public static final int NONE = 5;

    public final int kind;
    public final double lat;
    public final double lon;
    /** Age of the fix for {@link #CURRENT}, {@link #MANUAL}, {@link #OLD}; otherwise unknown. */
    public final long ageMs;

    private Origin(int kind, double lat, double lon, long ageMs) {
        this.kind = kind;
        this.lat = lat;
        this.lon = lon;
        this.ageMs = ageMs;
    }

    /**
     * @param hasAnchor   an anchor is set
     * @param following   the map follows the position (the user has not moved it by hand)
     * @param hasFix      a fix is held
     * @param fixManual   that fix was set by hand
     * @param fixMs       its monotonic time
     * @param hasCenter   the map center is known
     * @param nowMs       monotonic time now
     */
    public static Origin decide(boolean hasAnchor, double anchorLat, double anchorLon,
            boolean following, boolean hasFix, boolean fixManual, double fixLat, double fixLon, long fixMs,
            boolean hasCenter, double centerLat, double centerLon, long nowMs) {
        if (hasAnchor) {
            return new Origin(ANCHOR, anchorLat, anchorLon, LocationFreshness.AGE_UNKNOWN);
        }
        if (hasFix && following) {
            long age = LocationFreshness.ageMs(fixMs, nowMs);
            int kind = fixManual ? MANUAL : (LocationFreshness.isStale(age) ? OLD : CURRENT);
            return new Origin(kind, fixLat, fixLon, age);
        }
        if (hasCenter) {
            return new Origin(MAP_CENTER, centerLat, centerLon, LocationFreshness.AGE_UNKNOWN);
        }
        if (hasFix) {
            long age = LocationFreshness.ageMs(fixMs, nowMs);
            int kind = fixManual ? MANUAL : (LocationFreshness.isStale(age) ? OLD : CURRENT);
            return new Origin(kind, fixLat, fixLon, age);
        }
        return new Origin(NONE, Double.NaN, Double.NaN, LocationFreshness.AGE_UNKNOWN);
    }

    /** A fix (current, hand-set or old) rather than the anchor or the map. */
    public boolean isFix() {
        return kind == CURRENT || kind == MANUAL || kind == OLD;
    }
}
