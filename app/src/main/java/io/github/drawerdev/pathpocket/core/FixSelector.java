// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/**
 * Decides which location fix is "where you are", whatever provider it comes from. Pure Java;
 * times are monotonic milliseconds (elapsedRealtime).
 *
 * <p>The idea: the last fix's error grows with time, because the person may have moved. Its
 * error now is {@code accuracy + maxSpeed * secondsSince}. A new fix is taken when it is not
 * clearly worse than that grown error.
 */
public final class FixSelector {
    /** Accuracy assumed for a fix that carries none. Used everywhere, so the rules agree. */
    public static final float UNKNOWN_ACCURACY_M = 50f;

    /** Fastest plausible speed on foot, for growing the last fix's error. */
    public static final float WALK_MAX_SPEED_MPS = 2f;
    /** Fastest plausible speed on a bicycle. */
    public static final float BIKE_MAX_SPEED_MPS = 8f;

    /**
     * A fix that is already this old when it arrives is a replay of an old position (some
     * network providers repeat their last fix), not news.
     */
    public static final long MAX_AGE_ON_ARRIVAL_MS = 30000L;

    /**
     * From another provider, a fix must be clearly better than the grown error: otherwise the
     * marker jumps back and forth between two sources that see the person slightly differently.
     */
    public static final float OTHER_PROVIDER_FACTOR = 0.8f;

    /**
     * From the same provider, a fix may be somewhat worse than the grown error: a provider's own
     * accuracy goes up and down from fix to fix (GPS under trees, between buildings), and dropping
     * those fixes would freeze the marker. Only a sudden, large drop in quality is held back.
     */
    public static final float SAME_PROVIDER_FACTOR = 3f;

    /** Provider name of a position the user set by hand ("I am here"). */
    public static final String MANUAL = "manual";

    /** A hand-set position is never taken as sharper than this. */
    public static final float MANUAL_MIN_ACCURACY_M = 15f;

    /** How far off the user may be when aiming the crosshair: about 5 mm on the screen. */
    public static final float MANUAL_AIM_MM = 5f;

    private FixSelector() {
    }

    /**
     * Accuracy of a hand-set position: what {@link #MANUAL_AIM_MM} on the screen covers at the
     * zoom it was set at, but at least {@link #MANUAL_MIN_ACCURACY_M}. Aiming on a zoomed-out map
     * gives a rough position, and it is treated as one.
     *
     * @param metersPerPixel ground resolution of the map where the position was set
     * @param pixelsPerMm    screen pixels in one millimetre
     */
    public static float manualAccuracyM(double metersPerPixel, double pixelsPerMm) {
        double m = metersPerPixel * pixelsPerMm * MANUAL_AIM_MM;
        if (Double.isNaN(m) || Double.isInfinite(m) || m < MANUAL_MIN_ACCURACY_M) {
            return MANUAL_MIN_ACCURACY_M;
        }
        return (float) m;
    }

    /**
     * Whether to take a fix while a hand-set position is held. The user set it because the device
     * was wrong, and an old GPS can be wrong while claiming to be sharp. So a fix must both
     * <ul>
     * <li>agree: lie within the hand-set position's grown error plus its own accuracy, and</li>
     * <li>be good: as for another provider, accuracy at most 0.8 times the grown error.</li>
     * </ul>
     * There is no "stale, so take anything": the grown error keeps widening, so a fix that
     * disagrees at first is taken once the user could have walked that far.
     *
     * @param distanceM distance between the hand-set position and the new fix
     */
    public static boolean shouldAcceptAfterManual(float manualAccM, long manualMs,
            float accM, long fixMs, long nowMs, double distanceM, float maxSpeedMps, long maxAgeOnArrivalMs) {
        if (fixMs > 0L && nowMs > 0L && nowMs - fixMs > maxAgeOnArrivalMs) {
            return false;
        }
        if (fixMs <= manualMs) {
            return false;
        }
        if (Double.isNaN(distanceM)) {
            return false;
        }
        float grown = grownErrorM(manualAccM, manualMs, fixMs, maxSpeedMps);
        boolean agrees = distanceM <= grown + accM;
        boolean good = accM <= grown * OTHER_PROVIDER_FACTOR;
        return agrees && good;
    }

    public static float accuracyOrDefault(boolean hasAccuracy, float accuracyM) {
        if (!hasAccuracy || Float.isNaN(accuracyM) || accuracyM <= 0f) {
            return UNKNOWN_ACCURACY_M;
        }
        return accuracyM;
    }

    /** @param travelMode "bicycle" or anything else (on foot) */
    public static float maxSpeedMps(String travelMode) {
        return "bicycle".equals(travelMode) ? BIKE_MAX_SPEED_MPS : WALK_MAX_SPEED_MPS;
    }

    /** The last fix's error at {@code atMs}: its accuracy plus how far the person may have gone. */
    public static float grownErrorM(float lastAccM, long lastFixMs, long atMs, float maxSpeedMps) {
        long sinceMs = Math.max(0L, atMs - lastFixMs);
        return lastAccM + maxSpeedMps * (sinceMs / 1000f);
    }

    /**
     * Whether to take a fix that just arrived.
     *
     * @param hasLast      a fix is held
     * @param lastProvider provider of the held fix
     * @param lastAccM     its accuracy
     * @param lastFixMs    its monotonic time (0 or less: unknown)
     * @param provider     provider of the new fix
     * @param accM         accuracy of the new fix ({@link #accuracyOrDefault} already applied)
     * @param fixMs        monotonic time of the new fix
     * @param nowMs        monotonic time now
     * @param maxSpeedMps  from {@link #maxSpeedMps}
     */
    public static boolean shouldAccept(boolean hasLast, String lastProvider, float lastAccM, long lastFixMs,
            String provider, float accM, long fixMs, long nowMs, float maxSpeedMps) {
        return decide(hasLast, lastProvider, lastAccM, lastFixMs, provider, accM, fixMs, nowMs,
                maxSpeedMps, MAX_AGE_ON_ARRIVAL_MS);
    }

    /**
     * Whether to take a fix the system remembered (getLastKnownLocation) at start-up. Same rules,
     * except that its age does not matter: an old fix is still shown, greyed out with its age.
     */
    public static boolean shouldAcceptRemembered(boolean hasLast, String lastProvider, float lastAccM,
            long lastFixMs, String provider, float accM, long fixMs, long nowMs, float maxSpeedMps) {
        return decide(hasLast, lastProvider, lastAccM, lastFixMs, provider, accM, fixMs, nowMs,
                maxSpeedMps, Long.MAX_VALUE);
    }

    private static boolean decide(boolean hasLast, String lastProvider, float lastAccM, long lastFixMs,
            String provider, float accM, long fixMs, long nowMs, float maxSpeedMps, long maxAgeOnArrivalMs) {
        if (fixMs > 0L && nowMs > 0L && nowMs - fixMs > maxAgeOnArrivalMs) {
            return false;
        }
        if (!hasLast || lastFixMs <= 0L) {
            return true;
        }
        if (fixMs <= lastFixMs) {
            // Older than (or the same fix as) the one held: taking it would move time backwards.
            return false;
        }
        if (LocationFreshness.isStale(lastFixMs, nowMs)) {
            return true;
        }
        float grown = grownErrorM(lastAccM, lastFixMs, fixMs, maxSpeedMps);
        boolean sameProvider = provider != null && provider.equals(lastProvider);
        float factor = sameProvider ? SAME_PROVIDER_FACTOR : OTHER_PROVIDER_FACTOR;
        return accM <= grown * factor;
    }
}
