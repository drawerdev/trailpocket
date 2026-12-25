// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

public class GeoMathMilesTest {

    @After
    public void backToKilometres() {
        GeoMath.setImperial(false);
    }

    @Test
    public void unitFollowsSettingThenCountry() {
        assertTrue(GeoMath.useMiles("auto", "US"));
        assertTrue(GeoMath.useMiles("auto", "GB"));
        assertTrue(GeoMath.useMiles("auto", "LR"));
        assertFalse(GeoMath.useMiles("auto", "JP"));
        assertFalse(GeoMath.useMiles("km", "US"));
        assertTrue(GeoMath.useMiles("mi", "JP"));
    }

    @Test
    public void milesAndFeet() {
        GeoMath.setImperial(true);
        assertEquals("0 ft", GeoMath.formatDistance(-1.0, false));
        assertEquals("330 ft", GeoMath.formatDistance(100.0, false));
        assertEquals("0.3 mi", GeoMath.formatDistance(483.0, false));
        assertEquals("10 mi", GeoMath.formatDistance(16093.44, false));
        assertEquals("125 ft", GeoMath.formatElevation(38.0));
    }

    @Test
    public void spokenDistance() {
        assertEquals("500 feet", GeoMath.formatSpokenDistance(152.4, false));
        assertEquals("0.3 miles", GeoMath.formatSpokenDistance(483.0, false));
        assertEquals("1 mile", GeoMath.formatSpokenDistance(1609.344, false));
        assertEquals("2 miles", GeoMath.formatSpokenDistance(3218.7, false));
    }

    @Test
    public void kilometresStayAsBefore() {
        assertEquals("38m", GeoMath.formatElevation(38.0));
        assertEquals("120 m", GeoMath.formatDistance(120.0, false));
    }
}
