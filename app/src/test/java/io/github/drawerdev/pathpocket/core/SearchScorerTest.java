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
}
