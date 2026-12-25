// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LocationStatusTest {
    private static final long NOW = 5000000L;
    private static final int OK = LocationFreshness.SOURCES_OK;

    @Test
    public void settingsComeFirst() {
        assertEquals(LocationStatus.NONE, LocationStatus.status(true, LocationFreshness.SOURCES_NONE,
                true, true, false, 0L, true, NOW, 5f, NOW));
        assertEquals(LocationStatus.GPS_OFF, LocationStatus.status(true, LocationFreshness.SOURCES_GPS_OFF,
                true, true, false, 0L, true, NOW, 40f, NOW));
    }

    @Test
    public void manualComesBeforeEverything() {
        assertEquals(LocationStatus.MANUAL, LocationStatus.status(true, false, LocationFreshness.SOURCES_NONE,
                true, true, false, 0L, true, NOW, 30f, NOW));
        assertEquals(LocationStatus.SEARCHING, LocationStatus.status(false, false, OK,
                true, true, true, 0L, false, 0L, 0f, NOW));
    }

    @Test
    public void searchingWithoutAnyGpsFix() {
        assertEquals(LocationStatus.SEARCHING, LocationStatus.status(true, OK,
                true, true, true, 0L, false, 0L, 0f, NOW));
    }

    @Test
    public void searchingWhenGpsWentQuiet() {
        // A network fix keeps coming, but GPS has been quiet for 11 s.
        assertEquals(LocationStatus.SEARCHING, LocationStatus.status(true, OK,
                true, true, true, NOW - 11000L, true, NOW - 1000L, 30f, NOW));
    }

    @Test
    public void notSearchingWhileGpsDelivers() {
        assertEquals(LocationStatus.OK, LocationStatus.status(true, OK,
                true, true, true, NOW - 1000L, true, NOW - 1000L, 6f, NOW));
    }

    @Test
    public void notSearchingWithoutFinePermissionOrListening() {
        assertEquals(LocationStatus.OK, LocationStatus.status(true, OK,
                true, false, true, 0L, true, NOW - 1000L, 50f, NOW));
        assertEquals(LocationStatus.OK, LocationStatus.status(true, OK,
                false, true, true, 0L, false, 0L, 0f, NOW));
    }

    @Test
    public void roughFreshFix() {
        assertEquals(LocationStatus.ROUGH, LocationStatus.status(true, OK,
                true, false, true, 0L, true, NOW - 1000L, 1200f, NOW));
    }

    @Test
    public void roughButStaleFixIsLeftToTheStaleLine() {
        long old = NOW - LocationFreshness.STALE_AFTER_MS - 1000L;
        assertEquals(LocationStatus.OK, LocationStatus.status(true, OK,
                true, false, true, 0L, true, old, 1200f, NOW));
    }

    @Test
    public void satellitesOnlyWhileSearchingAndKnown() {
        assertTrue(LocationStatus.showSatellites(LocationStatus.SEARCHING, 2, 9));
        assertTrue(LocationStatus.showSatellites(LocationStatus.SEARCHING, 0, 0));
        assertFalse(LocationStatus.showSatellites(LocationStatus.SEARCHING,
                LocationStatus.SATELLITES_UNKNOWN, LocationStatus.SATELLITES_UNKNOWN));
        assertFalse(LocationStatus.showSatellites(LocationStatus.OK, 8, 12));
    }

    @Test
    public void whileJustLookingAFreshNetworkFixIsEnough() {
        // GPS never found (indoors), but Wi-Fi gives the position.
        assertEquals(LocationStatus.OK, LocationStatus.status(false, OK,
                true, true, true, 0L, true, NOW - 1000L, 12f, NOW));
        assertEquals(LocationStatus.ROUGH, LocationStatus.status(false, OK,
                true, true, true, 0L, true, NOW - 1000L, 1200f, NOW));
        long old = NOW - LocationFreshness.STALE_AFTER_MS - 1000L;
        assertEquals(LocationStatus.SEARCHING, LocationStatus.status(false, OK,
                true, true, true, 0L, true, old, 12f, NOW));
    }
}
