// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link OsmPoiFormatter}.
 */
public class OsmPoiFormatterTest {

    @Test
    public void namelessPublicToilet_keepsNameAndUtilityTags() {
        Map<String, String> tags = OsmPoiFormatter.parseRawTagLines(
                "amenity=toilets\nwheelchair=yes\nopening_hours=24/7\nfee=no\n"
        );
        assertFalse(OsmPoiFormatter.matchesCategory(tags, "station"));

        OsmPoiFormatter.PoiSummary ja = OsmPoiFormatter.formatSummary(tags, null, "", true);
        assertTrue(ja.synthesizedName);
        assertTrue(ja.displayName.contains("\u516c\u8846\u30c8\u30a4\u30ec"));
        assertTrue(ja.localizedCategory.contains("\u30c8\u30a4\u30ec"));
        assertTrue(ja.displayName.contains("[24h]"));
        assertTrue(ja.displayName.contains("\u267f"));

        OsmPoiFormatter.PoiSummary en = OsmPoiFormatter.formatSummary(tags, null, "", false);
        assertTrue(en.synthesizedName);
        assertTrue(en.displayName.contains("Public Toilet"));
    }

    @Test
    public void eateries_haveLabelsAndNamelessOnesAreLeftOut() {
        String[][] labels = {
                {"restaurant", "\u98f2\u98df\u5e97"},
                {"fast_food", "\u30d5\u30a1\u30b9\u30c8\u30d5\u30fc\u30c9"},
                {"cafe", "\u30ab\u30d5\u30a7"},
                {"pub", "\u30d1\u30d6\uff0f\u5c45\u9152\u5c4b"},
                {"bar", "\u30d0\u30fc"},
                {"food_court", "\u30d5\u30fc\u30c9\u30b3\u30fc\u30c8"},
                {"ice_cream", "\u30a2\u30a4\u30b9\u30af\u30ea\u30fc\u30e0\u5e97"},
        };
        for (String[] pair : labels) {
            Map<String, String> named = OsmPoiFormatter.parseRawTagLines("name=A\namenity=" + pair[0] + "\n");
            assertEquals(pair[1], OsmPoiFormatter.formatSummary(named, "eat", "", true).localizedCategory);
            Map<String, String> nameless = OsmPoiFormatter.parseRawTagLines("amenity=" + pair[0] + "\n");
            assertEquals("", OsmPoiFormatter.formatSummary(nameless, "eat", "", true).displayName);
            assertEquals("", OsmPoiFormatter.formatSummary(nameless, null, "", true).displayName);
        }
    }

    @Test
    public void stationAndBusStop_areStrictlySeparated() {
        Map<String, String> busStop = OsmPoiFormatter.parseRawTagLines(
                "name=Kanda-eki\nhighway=bus_stop\n"
        );
        assertTrue(OsmPoiFormatter.matchesCategory(busStop, "bus_stop"));
        assertFalse(OsmPoiFormatter.matchesCategory(busStop, "station"));

        Map<String, String> railStation = OsmPoiFormatter.parseRawTagLines(
                "name=Kanda\nrailway=station\n"
        );
        assertTrue(OsmPoiFormatter.matchesCategory(railStation, "station"));
        assertFalse(OsmPoiFormatter.matchesCategory(railStation, "bus_stop"));
    }

    @Test
    public void emergencyCategory_rescuesWaterAndFiltersNamelessPark() {
        Map<String, String> water = OsmPoiFormatter.parseRawTagLines(
                "amenity=drinking_water\nele=38\n"
        );
        assertTrue(OsmPoiFormatter.matchesCategory(water, "emergency"));
        OsmPoiFormatter.PoiSummary waterSummary = OsmPoiFormatter.formatSummary(
                water, "emergency", "Drinking water", true);
        assertTrue(waterSummary.synthesizedName);
        assertFalse(waterSummary.displayName.isEmpty());
        assertTrue(waterSummary.badges.contains("38m"));

        Map<String, String> barePark = OsmPoiFormatter.parseRawTagLines("leisure=park\n");
        OsmPoiFormatter.PoiSummary parkSummary = OsmPoiFormatter.formatSummary(
                barePark, "emergency", "Parks", false);
        assertEquals("", parkSummary.displayName);
    }

    @Test
    public void foodSuppliesNeedCategory_coversJapanLocalShopsMarketsAndMichinoeki() {
        Map<String, String> farmStand = OsmPoiFormatter.parseRawTagLines(
                "shop=farm\nname=JA\u76f4\u58f2\u6240\n");
        Map<String, String> michinoeki = OsmPoiFormatter.parseRawTagLines(
                "highway=services\nservices=michinoeki\nname=\u9053\u306e\u99c5 \u7bb1\u6839\n");
        Map<String, String> kiosk = OsmPoiFormatter.parseRawTagLines("shop=kiosk\n");
        Map<String, String> market = OsmPoiFormatter.parseRawTagLines("amenity=marketplace\n");

        assertTrue(OsmPoiFormatter.matchesCategory(
                farmStand, SpotlightProfile.CAT_FOOD_SUPPLIES, SpotlightProfile.PROFILE_JAPAN));
        assertTrue(OsmPoiFormatter.matchesCategory(
                michinoeki, SpotlightProfile.CAT_FOOD_SUPPLIES, SpotlightProfile.PROFILE_JAPAN));
        assertTrue(OsmPoiFormatter.matchesCategory(
                kiosk, SpotlightProfile.CAT_FOOD_SUPPLIES, SpotlightProfile.PROFILE_GLOBAL));
        assertTrue(OsmPoiFormatter.matchesCategory(
                market, SpotlightProfile.CAT_FOOD_SUPPLIES, SpotlightProfile.PROFILE_GLOBAL));

        OsmPoiFormatter.PoiSummary marketJa = OsmPoiFormatter.formatSummary(
                market, SpotlightProfile.CAT_FOOD_SUPPLIES, "", true);
        assertTrue(marketJa.synthesizedName);
        assertFalse(marketJa.displayName.isEmpty());
    }

    @Test
    public void spotlightProfile_resolvesAutoBetweenJapanAndGlobal() {
        assertEquals(SpotlightProfile.PROFILE_JAPAN,
                SpotlightProfile.resolveEffectiveProfile(
                        SpotlightProfile.PROFILE_AUTO, 35.68, 139.76, false));
        assertEquals(SpotlightProfile.PROFILE_GLOBAL,
                SpotlightProfile.resolveEffectiveProfile(
                        SpotlightProfile.PROFILE_AUTO, 48.85, 2.35, true));
        assertEquals(SpotlightProfile.PROFILE_JAPAN,
                SpotlightProfile.resolveEffectiveProfile(
                        SpotlightProfile.PROFILE_AUTO, Double.NaN, Double.NaN, true));
        assertEquals(SpotlightProfile.PROFILE_GLOBAL,
                SpotlightProfile.resolveEffectiveProfile(
                        SpotlightProfile.PROFILE_AUTO, 48.85, 2.35, false));
        assertEquals(SpotlightProfile.PROFILE_JAPAN,
                SpotlightProfile.resolveEffectiveProfile(
                        SpotlightProfile.PROFILE_JAPAN, 48.85, 2.35, false));
        assertEquals(SpotlightProfile.PROFILE_GLOBAL,
                SpotlightProfile.resolveEffectiveProfile(
                        SpotlightProfile.PROFILE_GLOBAL, 35.68, 139.76, true));
    }

    @Test
    public void emergencyProfiles_matchBroadNeedsTags() {
        Map<String, String> clinic = OsmPoiFormatter.parseRawTagLines(
                "amenity=clinic\n");
        Map<String, String> well = OsmPoiFormatter.parseRawTagLines(
                "man_made=water_well\n");
        Map<String, String> hall = OsmPoiFormatter.parseRawTagLines(
                "amenity=community_centre\nname=\u4e2d\u592e\u516c\u6c11\u9928\n");

        assertTrue(OsmPoiFormatter.matchesCategory(
                clinic, SpotlightProfile.CAT_EMERGENCY, SpotlightProfile.PROFILE_GLOBAL));
        assertTrue(OsmPoiFormatter.matchesCategory(
                well, SpotlightProfile.CAT_EMERGENCY, SpotlightProfile.PROFILE_JAPAN));
        assertTrue(OsmPoiFormatter.matchesCategory(
                hall, SpotlightProfile.CAT_EMERGENCY, SpotlightProfile.PROFILE_JAPAN));
    }

    @Test
    public void addedKinds_labelNamedPlacesOnly() {
        String[] kinds = {
                "highway=traffic_signals", "highway=motorway_junction", "tourism=information",
                "tourism=hotel", "tourism=attraction", "tourism=museum", "amenity=place_of_worship",
                "amenity=bank", "amenity=post_office", "amenity=library", "amenity=university",
                "amenity=parking", "amenity=fuel", "amenity=kindergarten",
        };
        for (String kind : kinds) {
            Map<String, String> nameless = OsmPoiFormatter.parseRawTagLines(kind);
            assertEquals(kind, "", OsmPoiFormatter.formatSummary(nameless, null, "", true).displayName);
            Map<String, String> named = OsmPoiFormatter.parseRawTagLines("name=A\n" + kind);
            OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(named, null, "", false);
            assertEquals("A", summary.displayName);
            assertFalse(kind, summary.localizedCategory.equals(kind.substring(kind.indexOf('=') + 1)));
        }
        // An older label still names a place that also carries an added one.
        Map<String, String> both = OsmPoiFormatter.parseRawTagLines("amenity=fuel\nshop=convenience");
        assertEquals("Convenience Store", OsmPoiFormatter.formatSummary(both, null, "", false).displayName);
    }
}

