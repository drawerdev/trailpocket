// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FixSelectorTest {
    private static final float WALK = FixSelector.WALK_MAX_SPEED_MPS;
    private static final float BIKE = FixSelector.BIKE_MAX_SPEED_MPS;
    /** Some time after boot, so that "0 = unknown" never applies by accident. */
    private static final long T0 = 1000000L;

    private static boolean live(String lastProv, float lastAcc, long lastMs,
            String prov, float acc, long fixMs, float speed) {
        return FixSelector.shouldAccept(true, lastProv, lastAcc, lastMs, prov, acc, fixMs, fixMs, speed);
    }

    @Test
    public void unknownAccuracyIsFiftyMeters() {
        assertEquals(50f, FixSelector.accuracyOrDefault(false, 3f), 0f);
        assertEquals(50f, FixSelector.accuracyOrDefault(true, 0f), 0f);
        assertEquals(50f, FixSelector.accuracyOrDefault(true, Float.NaN), 0f);
        assertEquals(7f, FixSelector.accuracyOrDefault(true, 7f), 0f);
    }

    @Test
    public void speedByTravelMode() {
        assertEquals(2f, FixSelector.maxSpeedMps("foot"), 0f);
        assertEquals(2f, FixSelector.maxSpeedMps(null), 0f);
        assertEquals(8f, FixSelector.maxSpeedMps("bicycle"), 0f);
    }

    @Test
    public void errorGrowsWithTime() {
        assertEquals(5f, FixSelector.grownErrorM(5f, T0, T0, WALK), 0.001f);
        assertEquals(25f, FixSelector.grownErrorM(5f, T0, T0 + 10000L, WALK), 0.001f);
        assertEquals(5f, FixSelector.grownErrorM(5f, T0, T0 - 5000L, WALK), 0.001f);
    }

    @Test
    public void firstFixIsTaken() {
        assertTrue(FixSelector.shouldAccept(false, "", 0f, 0L, "network", 2000f, T0, T0, WALK));
    }

    @Test
    public void fixOlderThanHeldIsDropped() {
        // A network fix stamped before the GPS fix already held, even if it claims better accuracy.
        assertFalse(live("gps", 10f, T0, "network", 3f, T0 - 2000L, WALK));
        assertFalse(live("gps", 10f, T0, "gps", 3f, T0, WALK));
    }

    @Test
    public void replayedOldFixIsDropped() {
        long now = T0 + 60000L;
        assertFalse(FixSelector.shouldAccept(false, "", 0f, 0L, "network", 20f, T0, now, WALK));
        assertFalse(FixSelector.shouldAccept(true, "gps", 10f, T0 - 300000L, "network", 20f, T0, now, WALK));
    }

    @Test
    public void rememberedFixMayBeOld() {
        long now = T0 + 4L * 60L * 60L * 1000L;
        assertTrue(FixSelector.shouldAcceptRemembered(false, "", 0f, 0L, "network", 20f, T0, now, WALK));
        // But it must still be newer than what is held.
        assertFalse(FixSelector.shouldAcceptRemembered(true, "gps", 10f, T0 + 1000L, "network", 20f, T0, now, WALK));
    }

    @Test
    public void gpsAfterGpsIsTakenWhenAccuracyWobbles() {
        assertTrue(live("gps", 5f, T0, "gps", 8f, T0 + 1000L, WALK));
        assertTrue(live("gps", 5f, T0, "gps", 12f, T0 + 1000L, WALK));
    }

    @Test
    public void suddenRoughFixFromSameProviderIsHeldBack() {
        // GPS 5 m, then 40 m a second later: grown error 7 m, three times that is 21 m.
        assertFalse(live("gps", 5f, T0, "gps", 40f, T0 + 1000L, WALK));
        // Five seconds later the grown error is 15 m, and 40 m is within three times that.
        assertTrue(live("gps", 5f, T0, "gps", 40f, T0 + 5000L, WALK));
    }

    @Test
    public void veryRoughNetworkFixRightAfterGoodOneIsDropped() {
        assertFalse(live("network", 25f, T0, "network", 900f, T0 + 4000L, WALK));
    }

    @Test
    public void anyFixIsTakenOnceHeldFixIsStale() {
        long later = T0 + LocationFreshness.STALE_AFTER_MS + 1000L;
        assertTrue(live("gps", 5f, T0, "network", 900f, later, WALK));
    }

    @Test
    public void worseNetworkShortlyAfterGpsIsDropped() {
        assertFalse(live("gps", 10f, T0, "network", 25f, T0 + 5000L, WALK));
        assertFalse(live("gps", 10f, T0, "fused", 30f, T0 + 5000L, WALK));
    }

    @Test
    public void networkIsTakenOnceGpsIsGoneLongEnough() {
        // GPS 5 m held; a 30 m network fix needs 30 <= 0.8 * (5 + 2 t), so t >= 16.25 s on foot.
        assertFalse(live("gps", 5f, T0, "network", 30f, T0 + 16000L, WALK));
        assertTrue(live("gps", 5f, T0, "network", 30f, T0 + 17000L, WALK));
    }

    @Test
    public void bicycleSwitchesSooner() {
        // On a bicycle the same switch comes after about 4 s.
        assertTrue(live("gps", 5f, T0, "network", 30f, T0 + 5000L, BIKE));
    }

    @Test
    public void betterFixFromOtherProviderIsTaken() {
        assertTrue(live("gps", 40f, T0, "network", 20f, T0 + 1000L, WALK));
        assertTrue(live("gps", 5f, T0, "fused", 5f, T0 + 1000L, WALK));
    }
}
