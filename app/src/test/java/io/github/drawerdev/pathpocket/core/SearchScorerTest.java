// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link SearchScorer}.
 */
public class SearchScorerTest {

    private static final double CENTER_LAT = 35.681236;
    private static final double CENTER_LON = 139.767125;

    @Test
    public void rank_handlesEmptyInputsAndZeroLimit() {
        assertTrue(SearchScorer.rank("tokyo", CENTER_LAT, CENTER_LON, null, 10).isEmpty());
        assertTrue(SearchScorer.rank("tokyo", CENTER_LAT, CENTER_LON,
                Collections.<SearchScorer.Candidate>emptyList(), 10).isEmpty());
        assertTrue(SearchScorer.rank("tokyo", CENTER_LAT, CENTER_LON,
                Collections.singletonList(new SearchScorer.Candidate("1", "Tokyo", "city", CENTER_LAT, CENTER_LON, false)),
                0).isEmpty());
    }

    @Test
    public void rank_respectsTierOrderAndBookmarkAndDistance() {
        SearchScorer.Candidate substringBookmark = new SearchScorer.Candidate(
                "1", "New Tokyo Station", "station", 35.6812, 139.7671, true);
        SearchScorer.Candidate prefixPoi = new SearchScorer.Candidate(
                "2", "Tokyo Tower", "attraction", 35.6586, 139.7454, false);
        SearchScorer.Candidate exactFarPoi = new SearchScorer.Candidate(
                "3", "tokyo", "city", 35.7000, 139.8000, false);
        SearchScorer.Candidate exactBookmark = new SearchScorer.Candidate(
                "4", "Tokyo", "city", 35.7200, 139.8200, true);
        SearchScorer.Candidate prefixCloserPoi = new SearchScorer.Candidate(
                "5", "Tokyo Dome", "park", 35.6820, 139.7670, false);
        SearchScorer.Candidate unrelated = new SearchScorer.Candidate(
                "6", "Osaka Castle", "castle", 34.6873, 135.5262, true);

        List<SearchScorer.Candidate> ranked = SearchScorer.rank(
                "TOKYO",
                CENTER_LAT,
                CENTER_LON,
                Arrays.asList(substringBookmark, prefixPoi, exactFarPoi, exactBookmark, prefixCloserPoi, unrelated),
                10);

        assertEquals(5, ranked.size());
        // Exact matches first, bookmark beats non-bookmark
        assertEquals("4", ranked.get(0).getId());
        assertEquals("3", ranked.get(1).getId());
        // Prefix matches next, closer distance beats farther
        assertEquals("5", ranked.get(2).getId());
        assertEquals("2", ranked.get(3).getId());
        // Substring match next
        assertEquals("1", ranked.get(4).getId());
    }

    @Test
    public void rank_japaneseAndFullWidthAsciiQueries() {
        SearchScorer.Candidate exactJa = new SearchScorer.Candidate(
                "ja1", "\u6771\u4eac\u99c5", "station", 35.6812, 139.7671, false);
        SearchScorer.Candidate prefixJa = new SearchScorer.Candidate(
                "ja2", "\u6771\u4eac\u99c5\u524d\u516c\u5712", "park", 35.6815, 139.7675, false);
        SearchScorer.Candidate subJa = new SearchScorer.Candidate(
                "ja3", "\u65b0\u6771\u4eac\u99c5\u30d3\u30eb", "building", 35.6810, 139.7670, true);
        SearchScorer.Candidate fullWidthCafe = new SearchScorer.Candidate(
                "fw1", "\uff23\uff41\uff46\uff45\u3000\u6771\u4eac", "cafe", 35.6812, 139.7671, false);

        List<SearchScorer.Candidate> jaRanked = SearchScorer.rank(
                "\u6771\u4eac\u99c5",
                CENTER_LAT,
                CENTER_LON,
                Arrays.asList(subJa, prefixJa, exactJa),
                2);

        assertEquals(2, jaRanked.size());
        assertEquals("ja1", jaRanked.get(0).getId());
        assertEquals("ja2", jaRanked.get(1).getId());

        List<SearchScorer.Candidate> fwRanked = SearchScorer.rank(
                "cafe",
                CENTER_LAT,
                CENTER_LON,
                Collections.singletonList(fullWidthCafe),
                5);
        assertEquals(1, fwRanked.size());
        assertEquals("fw1", fwRanked.get(0).getId());
    }

    @Test
    public void rank_blankQuerySortsByBookmarkThenDistance() {
        SearchScorer.Candidate nearPoi = new SearchScorer.Candidate(
                "near", "Near POI", "shop", 35.6813, 139.7672, false);
        SearchScorer.Candidate farBookmark = new SearchScorer.Candidate(
                "bm", "Far Bookmark", "home", 35.7500, 139.8500, true);
        SearchScorer.Candidate farPoi = new SearchScorer.Candidate(
                "far", "Far POI", "shop", 35.7600, 139.8600, false);

        List<SearchScorer.Candidate> ranked = SearchScorer.rank(
                "   ",
                CENTER_LAT,
                CENTER_LON,
                Arrays.asList(farPoi, nearPoi, farBookmark),
                10);

        assertEquals(3, ranked.size());
        assertEquals("bm", ranked.get(0).getId());
        assertEquals("near", ranked.get(1).getId());
        assertEquals("far", ranked.get(2).getId());
    }

    private static SearchScorer.Candidate at(String id, String name, int kind, double north) {
        return new SearchScorer.Candidate(
                id, name, "", CENTER_LAT + north, CENTER_LON, false, "", 0, kind);
    }

    private static String ids(String query, SearchScorer.Candidate... candidates) {
        StringBuilder sb = new StringBuilder();
        for (SearchScorer.Candidate c : SearchScorer.rank(
                query, CENTER_LAT, CENTER_LON, Arrays.asList(candidates), 10)) {
            sb.append(c.getId()).append(' ');
        }
        return sb.toString().trim();
    }

    @Test
    public void rank_stationWordFindsTheStationFirst() {
        String okachimachi = "\u5fa1\u5f92\u753a";
        SearchScorer.Candidate station = at("st", okachimachi, SearchScorer.KIND_STATION, 0.03);
        SearchScorer.Candidate busExact = at("bus", okachimachi + "\u99c5\u524d", SearchScorer.KIND_BUS_STOP, 0.001);
        SearchScorer.Candidate shop = at("shop", okachimachi, SearchScorer.KIND_OTHER, 0.001);

        assertEquals("st bus", ids(okachimachi + "\u99c5", shop, busExact, station));
        assertEquals("st", ids(okachimachi + "\u3048\u304d", busExact, station));
        // The shortened word is only for stations.
        assertEquals("", ids(okachimachi + "\u99c5", shop));
    }

    @Test
    public void rank_englishAndBusStopWords() {
        SearchScorer.Candidate station = at("st", "Ueno", SearchScorer.KIND_STATION, 0.02);
        SearchScorer.Candidate bus = at("bus", "Ueno", SearchScorer.KIND_BUS_STOP, 0.01);
        assertEquals("st", ids("Ueno station", bus, station));
        assertEquals("bus", ids("ueno bus stop", bus, station));
        assertEquals("bus", ids("ueno\u30d0\u30b9\u505c", bus, station));
        assertEquals("bus", ids("ueno\u505c\u7559\u6240", bus, station));
    }

    @Test
    public void rank_stationWordAloneMatchesByKindName() {
        SearchScorer.Candidate near = new SearchScorer.Candidate(
                "near", "A", "\u99c5", CENTER_LAT + 0.001, CENTER_LON, false);
        SearchScorer.Candidate far = new SearchScorer.Candidate(
                "far", "B", "\u99c5", CENTER_LAT + 0.01, CENTER_LON, false);
        assertEquals("near far", ids("\u99c5", far, near));
    }

    @Test
    public void rank_putsStationsFirstWithinATierAndRoadsLast() {
        SearchScorer.Candidate shop = at("shop", "Ueno Books", SearchScorer.KIND_OTHER, 0.001);
        SearchScorer.Candidate station = at("st", "Ueno Okachimachi", SearchScorer.KIND_STATION, 0.05);
        SearchScorer.Candidate road = at("road", "Ueno", SearchScorer.KIND_ROAD, 0.0);
        assertEquals("st shop road", ids("ueno", road, shop, station));
    }

    @Test
    public void rank_mergesPointsOfOneStation() {
        SearchScorer.Candidate jr = at("jr", "Ueno", SearchScorer.KIND_STATION, 0.001);
        SearchScorer.Candidate metro = at("metro", "Ueno", SearchScorer.KIND_STATION, 0.003);
        SearchScorer.Candidate elsewhere = at("other", "Ueno", SearchScorer.KIND_STATION, 0.05);
        assertEquals("jr other", ids("ueno", metro, elsewhere, jr));
    }

    @Test
    public void normalize_ignoresMarksAndSmallKe() {
        assertEquals(SearchScorer.normalize("\u30bb\u30d6\u30f3\u30a4\u30ec\u30d6\u30f3"),
                SearchScorer.normalize("\u30bb\u30d6\u30f3-\u30a4\u30ec\u30d6\u30f3"));
        assertEquals("abcd", SearchScorer.normalize("A b\u30fbc\u2010d\u2019"));
        assertEquals(SearchScorer.normalize("\u30b1\u5c71"), SearchScorer.normalize("\u30f6\u5c71"));
        assertEquals("\u30b3\u30fc\u30d2\u30fc", SearchScorer.normalize("\u30b3\u30fc\u30d2\u30fc"));
        assertEquals("-", SearchScorer.normalize("-"));
    }

    @Test
    public void lookupWord_takesOffStopWords() {
        assertEquals("\u5fa1\u5f92\u753a", SearchScorer.lookupWord("\u5fa1\u5f92\u753a\u99c5"));
        assertEquals("Ueno", SearchScorer.lookupWord("Ueno Station"));
        assertEquals("\u99c5", SearchScorer.lookupWord("\u99c5"));
        assertEquals("Ueno", SearchScorer.lookupWord("Ueno"));
    }

    @Test
    public void collector_boundsMatchesButKeepsExactOnes() {
        SearchCollector collector = new SearchCollector(CENTER_LAT, CENTER_LON);
        for (int i = 0; i < 600; i++) {
            collector.add(at("n" + i, "x", SearchScorer.KIND_OTHER, i * 0.001), SearchScorer.TIER_CATEGORY);
        }
        assertEquals(SearchCollector.MAX_CATEGORY_MATCHES, collector.size());
        for (SearchScorer.Candidate c : collector.items()) {
            assertTrue(Integer.parseInt(c.getId().substring(1)) < SearchCollector.MAX_CATEGORY_MATCHES);
        }
        for (int i = 0; i < 600; i++) {
            collector.add(at("e" + i, "x", SearchScorer.KIND_OTHER, 1.0), SearchScorer.TIER_EXACT);
        }
        assertEquals(600 + SearchCollector.MAX_CATEGORY_MATCHES, collector.size());
    }

    @Test
    public void rank_kindWordListsNearestFirst() {
        String toilet = "\u30c8\u30a4\u30ec";
        SearchScorer.Candidate farExact = at("far", toilet, SearchScorer.KIND_OTHER, 0.33);
        SearchScorer.Candidate near = new SearchScorer.Candidate("near", "\u516c\u8846" + toilet,
                "\u516c\u8846" + toilet, CENTER_LAT + 0.002, CENTER_LON, false);
        SearchScorer.Candidate road = at("road", toilet, SearchScorer.KIND_ROAD, 0.0);
        SearchScorer.Candidate saved = new SearchScorer.Candidate(
                "saved", toilet, "", CENTER_LAT + 0.1, CENTER_LON, true);
        assertEquals("saved near far road", ids(toilet, road, farExact, near, saved));
    }

    @Test
    public void rank_farExactNameCountsAsBeginningUnlessAStation() {
        SearchScorer.Candidate farExact = at("far", "Ueno", SearchScorer.KIND_OTHER, 0.33);
        SearchScorer.Candidate farStation = at("st", "Ueno", SearchScorer.KIND_STATION, 0.4);
        SearchScorer.Candidate near = at("near", "Ueno Hall", SearchScorer.KIND_OTHER, 0.001);
        assertEquals("st near far", ids("ueno", farExact, near, farStation));
    }

    @Test
    public void rank_junctionsFollowPlacesInTheSameTier() {
        SearchScorer.Candidate signal = at("sig", "Ueno", SearchScorer.KIND_JUNCTION, 0.001);
        SearchScorer.Candidate shop = at("shop", "Ueno", SearchScorer.KIND_OTHER, 0.01);
        SearchScorer.Candidate road = at("road", "Ueno", SearchScorer.KIND_ROAD, 0.0);
        assertEquals("shop sig road", ids("ueno", signal, road, shop));
    }

    @Test
    public void rank_mergesBusStopsAcrossTheRoadButNotWithStations() {
        SearchScorer.Candidate a = at("a", "Ueno", SearchScorer.KIND_BUS_STOP, 0.001);
        SearchScorer.Candidate b = at("b", "Ueno", SearchScorer.KIND_BUS_STOP, 0.0013);
        SearchScorer.Candidate station = at("st", "Ueno", SearchScorer.KIND_STATION, 0.002);
        assertEquals("st a", ids("ueno", b, a, station));
    }

    @Test
    public void eitherNameMatchesAndTheBetterWayCounts() {
        SearchScorer.Candidate place = new SearchScorer.Candidate("1", "Okachimachi", "", 35.7, 139.77,
                false, "", 0, SearchScorer.KIND_STATION, "\u5fa1\u5f92\u753a");
        assertEquals(SearchScorer.TIER_EXACT, new SearchScorer.Query("Okachimachi").tier(place));
        assertEquals(SearchScorer.TIER_EXACT, new SearchScorer.Query("\u5fa1\u5f92\u753a").tier(place));
        assertEquals(SearchScorer.TIER_EXACT, new SearchScorer.Query("\u5fa1\u5f92\u753a\u99c5").tier(place));
    }
}
