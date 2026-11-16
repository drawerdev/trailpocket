// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Which location providers to listen to, how often, and which fixes to keep. Pure Java so the
 * rules can be unit-tested; times are monotonic milliseconds (elapsedRealtime).
 */
public final class LocationFilter {
    public static final String GPS = "gps";
    public static final String NETWORK = "network";
    public static final String PASSIVE = "passive";

    /**
     * GPS chips deliver about one fix per second. Asking for exactly that keeps the chip tracking
     * continuously; a longer interval lets some chips schedule fixes and lose the signal sooner.
     */
    public static final long GPS_INTERVAL_MS = 1000L;
    /** Network fixes cost Wi-Fi scans, so they are asked for less often. */
    public static final long NETWORK_INTERVAL_MS = 5000L;
    /** Other providers (for example "fused") combine sources and are cheap to ask often. */
    public static final long OTHER_INTERVAL_MS = 1000L;
    /**
     * No distance threshold: with one, a person standing still (or walking slowly) gets no fixes,
     * and the marker would turn "old" although GPS works.
     */
    public static final float MIN_DISTANCE_M = 0f;

    private LocationFilter() {
    }

    /**
     * Providers to request: always GPS and network (requests on a provider that is off now start
     * delivering when it is switched on), then any other provider the device offers, such as
     * "fused". The passive provider is left out: it only repeats fixes others asked for.
     */
    public static List<String> providersToRequest(Collection<String> deviceProviders) {
        List<String> out = new ArrayList<String>();
        out.add(GPS);
        out.add(NETWORK);
        if (deviceProviders != null) {
            for (String p : deviceProviders) {
                if (p != null && !p.isEmpty() && !PASSIVE.equals(p) && !out.contains(p)) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    public static long intervalMs(String provider) {
        if (GPS.equals(provider)) {
            return GPS_INTERVAL_MS;
        }
        if (NETWORK.equals(provider)) {
            return NETWORK_INTERVAL_MS;
        }
        return OTHER_INTERVAL_MS;
    }

    /** Movement below this is GPS jitter for drawing purposes. */
    public static final double SAME_SPOT_M = 1.5;
    /** Accuracy changes below this do not change the drawn circle noticeably. */
    public static final float SAME_ACCURACY_M = 3f;

    /**
     * Whether a new fix is, for drawing, the same as the one already on the map: then only the
     * marker's age needs refreshing, and the map need not be moved or redrawn.
     */
    public static boolean isSameSpot(double movedMeters, float accuracyChangeMeters) {
        return movedMeters < SAME_SPOT_M && accuracyChangeMeters < SAME_ACCURACY_M;
    }

    /**
     * Whether to take a new fix.
     *
     * @param hasLast      a fix was taken before
     * @param lastProvider provider of that fix
     * @param lastAcc      its accuracy in meters
     * @param lastMs       its monotonic time
     * @param provider     provider of the new fix
     * @param acc          accuracy of the new fix in meters
     * @param nowMs        monotonic time of the new fix
     */
    public static boolean shouldAccept(boolean hasLast, String lastProvider, float lastAcc, long lastMs,
            String provider, float acc, long nowMs) {
        if (!hasLast) {
            return true;
        }
        long sinceLastMs = Math.max(0L, nowMs - lastMs);
        // Shortly after a GPS fix, a non-GPS fix that is not clearly better would make the marker
        // jump back and forth between the two sources.
        if (!GPS.equals(provider) && GPS.equals(lastProvider)
                && sinceLastMs < 20000L && acc >= lastAcc * 0.8f) {
            return false;
        }
        // A very rough fix right after a good one is noise.
        if (acc > 150f && sinceLastMs < 15000L && lastAcc < 50f) {
            return false;
        }
        return true;
    }
}
