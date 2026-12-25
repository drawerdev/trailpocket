// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.Map;

/**
 * What a tap on the map may do, in the way common map apps behave.
 */
public final class MapTapPolicy {

    public enum Action { NOTHING, SELECT, CLEAR }

    private static final double HIT_RADIUS_DP = 18.0;
    private static final double MAX_HIT_RADIUS_METERS = 300.0;
    private static final int MIN_QUERY_ZOOM = 8;
    private static final int MAX_QUERY_ZOOM = 17;

    private MapTapPolicy() {
    }

    /** Whether a route, a straight guide line or navigation is on the screen or on its way. */
    public static boolean isRouteShown(boolean navActive, boolean calculating, boolean hasRoute, boolean directLine) {
        return navActive || calculating || hasRoute || directLine;
    }

    public static double hitRadiusMeters(double density, double metersPerPixel) {
        return Math.min(MAX_HIT_RADIUS_METERS, HIT_RADIUS_DP * density * metersPerPixel);
    }

    /** The tile zoom to read, so that only what the map draws at {@code mapZoom} can be picked. */
    public static byte queryZoom(int mapZoom) {
        return (byte) Math.max(MIN_QUERY_ZOOM, Math.min(MAX_QUERY_ZOOM, mapZoom));
    }

    /** While a route is shown the destination stays; otherwise a tap on nothing drops the selection. */
    public static Action onTap(boolean routeShown, boolean hasSelection, boolean hitPlace) {
        if (routeShown) {
            return Action.NOTHING;
        }
        if (hitPlace) {
            return Action.SELECT;
        }
        return hasSelection ? Action.CLEAR : Action.NOTHING;
    }

    /** A road drawn as a line. Service and rest areas carry a highway tag but are places. */
    public static boolean isRoad(Map<String, String> tags) {
        String highway = tags.get("highway");
        return highway != null && !highway.isEmpty()
                && !"services".equals(highway) && !"rest_area".equals(highway) && !"bus_stop".equals(highway);
    }

    /** Whether a way is an area with a name label, not a road, river, border or other line. */
    public static boolean isArea(Map<String, String> tags, boolean closed) {
        if (!closed || isRoad(tags) || tags.containsKey("waterway") || tags.containsKey("boundary")
                || tags.containsKey("route") || tags.containsKey("barrier")) {
            return false;
        }
        String railway = tags.get("railway");
        return !"rail".equals(railway) && !"subway".equals(railway) && !"light_rail".equals(railway)
                && !"tram".equals(railway) && !"monorail".equals(railway) && !"narrow_gauge".equals(railway);
    }
}
