// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LocationFreshnessTest {
    private static final long MIN = 60L * 1000L;
    private static final long HOUR = 60L * MIN;
    private static final long DAY = 24L * HOUR;
    private static final long NOW = 10L * DAY;

    @Test
    public void ageIsDifferenceOfMonotonicTimes() {
        assertEquals(5000L, LocationFreshness.ageMs(NOW - 5000L, NOW));
    }

    @Test
    public void futureFixCountsAsAgeZero() {
        assertEquals(0L, LocationFreshness.ageMs(NOW + 300L, NOW));
    }

    @Test
    public void missingTimestampIsUnknownAge() {
        assertEquals(LocationFreshness.AGE_UNKNOWN, LocationFreshness.ageMs(0L, NOW));
        assertEquals(LocationFreshness.AGE_UNKNOWN, LocationFreshness.ageMs(-5L, NOW));
        assertEquals(LocationFreshness.AGE_UNKNOWN, LocationFreshness.ageMs(NOW, 0L));
    }

    @Test
    public void freshUpToTwoMinutes() {
        assertFalse(LocationFreshness.isStale(NOW, NOW));
        assertFalse(LocationFreshness.isStale(NOW - 2L * MIN, NOW));
    }

    @Test
    public void staleAfterTwoMinutes() {
        assertTrue(LocationFreshness.isStale(NOW - 2L * MIN - 1L, NOW));
        assertTrue(LocationFreshness.isStale(NOW - 4L * HOUR, NOW));
    }

    @Test
    public void unknownAgeIsStale() {
        assertTrue(LocationFreshness.isStale(LocationFreshness.AGE_UNKNOWN));
        assertTrue(LocationFreshness.isStale(0L, NOW));
    }

    @Test
    public void minutesBelowOneHour() {
        assertEquals(LocationFreshness.UNIT_MINUTES, LocationFreshness.ageUnit(3L * MIN));
        assertEquals(3, LocationFreshness.ageCount(3L * MIN + 59L * 1000L));
        assertEquals(59, LocationFreshness.ageCount(HOUR - 1L));
    }

    @Test
    public void countIsAtLeastOne() {
        assertEquals(1, LocationFreshness.ageCount(10L * 1000L));
    }

    @Test
    public void hoursFromOneHourToTwoDays() {
        assertEquals(LocationFreshness.UNIT_HOURS, LocationFreshness.ageUnit(HOUR));
        assertEquals(1, LocationFreshness.ageCount(HOUR));
        // The 2026-11-16 report: about four hours old.
        assertEquals(4, LocationFreshness.ageCount(4L * HOUR + 20L * MIN));
        assertEquals(47, LocationFreshness.ageCount(2L * DAY - 1L));
    }

    @Test
    public void daysFromTwoDays() {
        assertEquals(LocationFreshness.UNIT_DAYS, LocationFreshness.ageUnit(2L * DAY));
        assertEquals(2, LocationFreshness.ageCount(2L * DAY));
        assertEquals(30, LocationFreshness.ageCount(30L * DAY + HOUR));
    }

    @Test
    public void gpsOnIsOkWhateverElse() {
        assertEquals(LocationFreshness.SOURCES_OK, LocationFreshness.sources(true, false, true));
        assertEquals(LocationFreshness.SOURCES_OK, LocationFreshness.sources(true, true, false));
    }

    @Test
    public void gpsOffWithNetwork() {
        assertEquals(LocationFreshness.SOURCES_GPS_OFF, LocationFreshness.sources(false, true, false));
    }

    @Test
    public void gpsOffAndAirplaneModeIsNone() {
        // The 2026-11-16 report: GPS off and airplane mode on.
        assertEquals(LocationFreshness.SOURCES_NONE, LocationFreshness.sources(false, true, true));
    }

    @Test
    public void bothOffIsNone() {
        assertEquals(LocationFreshness.SOURCES_NONE, LocationFreshness.sources(false, false, false));
    }
}
