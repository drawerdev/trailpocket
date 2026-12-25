// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * Which tags belong to the station, bus stop and restaurant categories.
 */
public class SpotlightProfileTest {

    private static void check(String lines, boolean station, boolean bus, boolean eat) {
        Map<String, String> tags = OsmPoiFormatter.parseRawTagLines(lines);
        for (String profile : new String[] { SpotlightProfile.PROFILE_JAPAN, SpotlightProfile.PROFILE_GLOBAL }) {
            assertEquals(lines, station,
                    SpotlightProfile.matchesCategory(tags, SpotlightProfile.CAT_STATION, profile));
            assertEquals(lines, bus,
                    SpotlightProfile.matchesCategory(tags, SpotlightProfile.CAT_BUS_STOP, profile));
            assertEquals(lines, eat,
                    SpotlightProfile.matchesCategory(tags, SpotlightProfile.CAT_EAT, profile));
        }
    }

    @Test
    public void stations() {
        check("railway=station", true, false, false);
        check("railway=halt", true, false, false);
        check("railway=tram_stop", true, false, false);
        check("station=subway", true, false, false);
        check("station=light_rail", true, false, false);
        check("station=monorail", true, false, false);
        check("amenity=ferry_terminal", false, false, false);
        check("amenity=taxi", false, false, false);
    }

    @Test
    public void busStops() {
        check("highway=bus_stop", false, true, false);
        check("amenity=bus_station", false, true, false);
        check("public_transport=platform\nbus=yes", false, true, false);
        check("public_transport=platform\nrailway=platform", false, false, false);
    }

    @Test
    public void restaurants() {
        for (String amenity : new String[] {
                "restaurant", "fast_food", "cafe", "pub", "bar", "food_court", "ice_cream" }) {
            check("amenity=" + amenity, false, false, true);
        }
        check("shop=convenience", false, false, false);
        check("amenity=toilets", false, false, false);
    }
}
