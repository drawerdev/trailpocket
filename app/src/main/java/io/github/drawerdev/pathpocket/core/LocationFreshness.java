// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/**
 * Decides whether a location fix is too old to be drawn as "where you are now", and what to tell
 * the user about the location sources. Pure Java: times are monotonic milliseconds
 * (elapsedRealtime), never wall-clock time, so clock changes cannot make a fix look fresh.
 */
public final class LocationFreshness {
    /** A fix older than this is shown greyed out with its age. */
    public static final long STALE_AFTER_MS = 2L * 60L * 1000L;

    /** Age is not known (the fix carries no monotonic timestamp). */
    public static final long AGE_UNKNOWN = -1L;

    /** Both GPS and network location can deliver fixes (as far as the settings tell). */
    public static final int SOURCES_OK = 0;
    /** GPS is off, but network location is on. Fixes, if any, are coarse. */
    public static final int SOURCES_GPS_OFF = 1;
    /** Neither GPS nor network location can deliver a fix. */
    public static final int SOURCES_NONE = 2;

    /** Units for {@link #ageUnit(long)}. */
    public static final int UNIT_MINUTES = 0;
    public static final int UNIT_HOURS = 1;
    public static final int UNIT_DAYS = 2;

    private static final long MINUTE_MS = 60L * 1000L;
    private static final long HOUR_MS = 60L * MINUTE_MS;
    private static final long DAY_MS = 24L * HOUR_MS;

    private LocationFreshness() {
    }

    /**
     * Age of a fix in milliseconds, or {@link #AGE_UNKNOWN} when the fix has no usable timestamp.
     * A fix stamped slightly in the future (rounding between clocks) counts as age 0.
     */
    public static long ageMs(long fixElapsedMs, long nowElapsedMs) {
        if (fixElapsedMs <= 0L || nowElapsedMs <= 0L) {
            return AGE_UNKNOWN;
        }
        return Math.max(0L, nowElapsedMs - fixElapsedMs);
    }

    /** A fix of unknown age is treated as stale: it must not look like the current position. */
    public static boolean isStale(long ageMs) {
        return ageMs == AGE_UNKNOWN || ageMs > STALE_AFTER_MS;
    }

    public static boolean isStale(long fixElapsedMs, long nowElapsedMs) {
        return isStale(ageMs(fixElapsedMs, nowElapsedMs));
    }

    /** The unit used to show an age: minutes below 1 hour, hours below 2 days, then days. */
    public static int ageUnit(long ageMs) {
        if (ageMs < HOUR_MS) {
            return UNIT_MINUTES;
        }
        if (ageMs < 2L * DAY_MS) {
            return UNIT_HOURS;
        }
        return UNIT_DAYS;
    }

    /** Whole units (rounded down, at least 1) of {@link #ageUnit(long)}. */
    public static int ageCount(long ageMs) {
        long count;
        switch (ageUnit(ageMs)) {
            case UNIT_MINUTES:
                count = ageMs / MINUTE_MS;
                break;
            case UNIT_HOURS:
                count = ageMs / HOUR_MS;
                break;
            default:
                count = ageMs / DAY_MS;
                break;
        }
        if (count < 1L) {
            return 1;
        }
        return count > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) count;
    }

    /**
     * What the location settings allow.
     *
     * @param gpsEnabled  GPS provider switched on
     * @param netEnabled  network provider switched on
     * @param airplaneOn  airplane mode on; network location then has no radio to work with
     */
    public static int sources(boolean gpsEnabled, boolean netEnabled, boolean airplaneOn) {
        if (gpsEnabled) {
            return SOURCES_OK;
        }
        if (netEnabled && !airplaneOn) {
            return SOURCES_GPS_OFF;
        }
        return SOURCES_NONE;
    }
}
