// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MapTapPolicyTest {

    @Test
    public void onTap_keepsTheDestinationWhileARouteIsShown() {
        assertEquals(MapTapPolicy.Action.NOTHING, MapTapPolicy.onTap(true, true, true));
        assertEquals(MapTapPolicy.Action.NOTHING, MapTapPolicy.onTap(true, true, false));
        assertEquals(MapTapPolicy.Action.SELECT, MapTapPolicy.onTap(false, true, true));
        assertEquals(MapTapPolicy.Action.CLEAR, MapTapPolicy.onTap(false, true, false));
        assertEquals(MapTapPolicy.Action.NOTHING, MapTapPolicy.onTap(false, false, false));
    }

    @Test
    public void isRouteShown_coversEveryKindOfRoute() {
        assertFalse(MapTapPolicy.isRouteShown(false, false, false, false));
        assertTrue(MapTapPolicy.isRouteShown(true, false, false, false));
        assertTrue(MapTapPolicy.isRouteShown(false, true, false, false));
        assertTrue(MapTapPolicy.isRouteShown(false, false, true, false));
        assertTrue(MapTapPolicy.isRouteShown(false, false, false, true));
    }

    @Test
    public void hitRadiusAndZoom_followTheMapScale() {
        assertEquals(36.0, MapTapPolicy.hitRadiusMeters(2.0, 1.0), 1e-9);
        assertEquals(3.6, MapTapPolicy.hitRadiusMeters(2.0, 0.1), 1e-9);
        assertEquals(300.0, MapTapPolicy.hitRadiusMeters(2.0, 100.0), 1e-9);
        assertEquals(17, MapTapPolicy.queryZoom(20));
        assertEquals(15, MapTapPolicy.queryZoom(15));
        assertEquals(8, MapTapPolicy.queryZoom(3));
    }

    @Test
    public void linesAreNotAreas() {
        assertTrue(MapTapPolicy.isArea(Collections.singletonMap("leisure", "park"), true));
        assertTrue(MapTapPolicy.isArea(Collections.singletonMap("highway", "services"), true));
        assertFalse(MapTapPolicy.isArea(Collections.singletonMap("leisure", "park"), false));
        assertFalse(MapTapPolicy.isArea(Collections.singletonMap("highway", "primary"), true));
        assertFalse(MapTapPolicy.isArea(Collections.singletonMap("waterway", "river"), true));
        assertFalse(MapTapPolicy.isArea(Collections.singletonMap("boundary", "administrative"), true));
        assertFalse(MapTapPolicy.isArea(Collections.singletonMap("railway", "rail"), true));
    }
}
