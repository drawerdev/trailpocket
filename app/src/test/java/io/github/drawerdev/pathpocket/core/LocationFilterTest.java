// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class LocationFilterTest {
    @Test
    public void alwaysAsksGpsAndNetworkFirst() {
        assertEquals(Arrays.asList("gps", "network"),
                LocationFilter.providersToRequest(Collections.<String>emptyList()));
        assertEquals(Arrays.asList("gps", "network"), LocationFilter.providersToRequest(null));
    }

    @Test
    public void addsOtherProvidersButNotPassive() {
        List<String> got = LocationFilter.providersToRequest(
                Arrays.asList("passive", "network", "fused", "gps"));
        assertEquals(Arrays.asList("gps", "network", "fused"), got);
    }

    @Test
    public void noDistanceThreshold() {
        assertEquals(0f, LocationFilter.MIN_DISTANCE_M, 0f);
    }

    @Test
    public void gpsAtOneSecond() {
        assertEquals(1000L, LocationFilter.intervalMs("gps"));
        assertEquals(5000L, LocationFilter.intervalMs("network"));
        assertEquals(1000L, LocationFilter.intervalMs("fused"));
    }

    @Test
    public void jitterIsSameSpot() {
        assertTrue(LocationFilter.isSameSpot(0.8, 1f));
    }

    @Test
    public void walkingIsNotSameSpot() {
        // Distance is measured from the last drawn fix, so slow walking still redraws every few seconds.
        assertFalse(LocationFilter.isSameSpot(1.5, 0f));
        assertFalse(LocationFilter.isSameSpot(0.5, 3f));
    }
}
