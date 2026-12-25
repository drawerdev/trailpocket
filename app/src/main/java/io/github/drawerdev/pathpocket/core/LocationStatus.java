// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/**
 * Why the location may not be good right now, for the location banner. Pure Java; times are
 * monotonic milliseconds (elapsedRealtime). Whether the marker is old is decided separately by
 * {@link LocationFreshness}, and shown as a second line.
 */
public final class LocationStatus {
    /** Nothing to report. */
    public static final int OK = 0;
    /** Neither GPS nor network location can deliver (settings or airplane mode). */
    public static final int NONE = 1;
    /** GPS is off; fixes, if any, come from the network and are rough. */
    public static final int GPS_OFF = 2;
    /** GPS is on and asked, but has not given a fix lately, and it is needed. */
    public static final int SEARCHING = 3;
    /** The current fix is fresh but rough. */
    public static final int ROUGH = 4;
    /**
     * The position was set by hand. Comes before everything else: the user chose it knowing the
     * device could not tell, so settings and satellites would only repeat that.
     */
    public static final int MANUAL = 5;

    /** GPS that has given no fix for this long counts as searching. */
    public static final long SEARCHING_AFTER_MS = 10000L;
    /** A fresh fix this rough or rougher is called rough. */
    public static final float ROUGH_FROM_M = 100f;

    /** Satellite count not known (no fine permission, or the device does not report it). */
    public static final int SATELLITES_UNKNOWN = -1;

    private LocationStatus() {
    }

    /**
     * @param needGps        guiding or recording: a network fix is not enough
     * @param sources        {@link LocationFreshness#sources}
     * @param listening      location updates are registered
     * @param fineGranted    precise location may be used (GPS needs it)
     * @param gpsEnabled     the GPS provider is switched on
     * @param lastGpsFixMs   monotonic time a GPS fix last arrived, 0 or less if none
     * @param hasFix         a fix is held
     * @param fixMs          its monotonic time
     * @param fixAccM        its accuracy
     * @param nowMs          monotonic time now
     */
    /** As {@link #status}, but {@link #MANUAL} while a hand-set position is held. */
    public static int status(boolean manual, boolean needGps, int sources, boolean listening, boolean fineGranted,
            boolean gpsEnabled, long lastGpsFixMs, boolean hasFix, long fixMs, float fixAccM, long nowMs) {
        if (manual) {
            return MANUAL;
        }
        return status(needGps, sources, listening, fineGranted, gpsEnabled, lastGpsFixMs, hasFix, fixMs, fixAccM, nowMs);
    }

    public static int status(boolean needGps, int sources, boolean listening, boolean fineGranted, boolean gpsEnabled,
            long lastGpsFixMs, boolean hasFix, long fixMs, float fixAccM, long nowMs) {
        if (sources == LocationFreshness.SOURCES_NONE) {
            return NONE;
        }
        if (sources == LocationFreshness.SOURCES_GPS_OFF) {
            return GPS_OFF;
        }
        boolean freshFix = hasFix && !LocationFreshness.isStale(fixMs, nowMs);
        if (listening && fineGranted && gpsEnabled && (needGps || !freshFix)
                && (lastGpsFixMs <= 0L || nowMs - lastGpsFixMs > SEARCHING_AFTER_MS)) {
            return SEARCHING;
        }
        if (freshFix && fixAccM >= ROUGH_FROM_M) {
            return ROUGH;
        }
        return OK;
    }

    /** Whether the satellite count is worth showing: only while searching, and only when known. */
    public static boolean showSatellites(int status, int used, int visible) {
        return status == SEARCHING && used >= 0 && visible >= 0;
    }
}
