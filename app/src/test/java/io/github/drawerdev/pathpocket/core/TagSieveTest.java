// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;
import org.mapsforge.core.model.Tag;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The first test of a word search must never drop what the full test would accept.
 */
public class TagSieveTest {

    @Test
    public void stableCharactersAreUnchangedByNfkc() {
        for (int i = 0; i <= 0xffff; i++) {
            char c = (char) i;
            // The ideographic space becomes a plain space; both are ignored.
            if (c != '\u3000' && SearchScorer.isNfkcStable(c)) {
                String s = String.valueOf(c);
                assertEquals(Integer.toHexString(i), s, Normalizer.normalize(s, Normalizer.Form.NFKC));
            }
        }
    }

    @Test
    public void contains_agreesWithNormalize() {
        String alphabet = "aAbB1 -'\u3000\u30fb\u2019\u2011\uff21\uff41\uff11\u30f6\u30b1\u30ab\uff76\uff9e"
                + "\u304b\u3099\u30fc\u99c5\u5fa1\ufa10\u309b\uff08(";
        Random random = new Random(1);
        for (int i = 0; i < 100000; i++) {
            String value = randomText(random, alphabet, 8);
            String word = SearchScorer.normalize(randomText(random, alphabet, 3));
            if (word.isEmpty() || SearchScorer.isIgnored(word.charAt(0))) {
                continue;
            }
            assertEquals(value + " / " + word,
                    SearchScorer.normalize(value).contains(word), TagSieve.contains(value, word));
        }
    }

    private static String randomText(Random random, String alphabet, int max) {
        StringBuilder sb = new StringBuilder();
        int length = 1 + random.nextInt(max);
        for (int i = 0; i < length; i++) {
            sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    @Test
    public void passes_everythingTheFullTestAccepts() {
        String[] places = {
                "name=\u5fa1\u5f92\u753a\nrailway=station",
                "name=\u5fa1\u5f92\u753a\u99c5\u524d\nhighway=bus_stop",
                "name=\uff76\uff8c\uff6a\namenity=cafe",
                "name:en=Ueno Park\nleisure=park",
                "brand=Seven-Eleven\nshop=convenience",
                "amenity=toilets\nwheelchair=yes\nopening_hours=24/7",
                "amenity=drinking_water", "highway=bus_stop", "railway=station", "station=subway",
                "station=monorail", "amenity=cinema\nname=X", "shop=florist\nname=Y",
                "highway=primary\nref=R17", "highway=traffic_signals\nname=\u4e0a\u91ce",
                "amenity=parking", "man_made=water_tap",
        };
        String[] words = {
                "\u5fa1\u5f92\u753a\u99c5", "\u5fa1\u5f92\u753a", "\u30ab\u30d5\u30a7", "ueno", "seveneleven",
                "\u30c8\u30a4\u30ec", "24h", "\u30d0\u30b9\u505c", "\u99c5", "cinema", "florist", "r17", "-",
                "\u4e0a\u91ce\u99c5", "\u6c34", "station", "\u4e57\u308a\u5834",
        };
        String[] categories = { null, SpotlightProfile.CAT_STATION, SpotlightProfile.CAT_BUS_STOP };
        for (String category : categories) {
            for (String word : words) {
                TagSieve sieve = new TagSieve(word, category, true);
                SearchScorer.Query query = new SearchScorer.Query(word);
                for (String place : places) {
                    Map<String, String> tags = OsmPoiFormatter.parseRawTagLines(place);
                    OsmPoiFormatter.PoiSummary summary =
                            OsmPoiFormatter.formatSummary(tags, category, "", true);
                    if (summary.displayName.isEmpty()) {
                        continue;
                    }
                    SearchScorer.Candidate candidate = new SearchScorer.Candidate(
                            "1", summary.displayName, summary.localizedCategory, 35.0, 139.0, false, "", 0,
                            SpotlightProfile.placeKind(tags));
                    if (query.tier(candidate) != SearchScorer.TIER_NO_MATCH) {
                        assertTrue(word + " / " + place + " / " + category, sieve.passes(tagList(tags)));
                    }
                }
            }
        }
        assertFalse(new TagSieve("ueno", null, true)
                .passes(tagList(OsmPoiFormatter.parseRawTagLines("name=Kanda\nrailway=station"))));
    }

    private static List<Tag> tagList(Map<String, String> tags) {
        List<Tag> list = new ArrayList<Tag>();
        for (Map.Entry<String, String> e : tags.entrySet()) {
            list.add(new Tag(e.getKey(), e.getValue()));
        }
        return list;
    }
}
