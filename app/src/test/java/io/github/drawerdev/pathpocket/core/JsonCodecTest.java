// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link JsonCodec} and {@link BookmarkItem}.
 */
public class JsonCodecTest {

    @Test
    public void bookmarks_roundTripWithEscapesAndJapanese() {
        BookmarkItem item1 = new BookmarkItem(
                "bm-1",
                "\u6771\u4eac\u99c5 \"Main\"",
                "Line1\nLine2\t\\slash\r\n\u0007bell",
                35.681236,
                139.767125,
                1700000000000L);
        BookmarkItem item2 = new BookmarkItem(
                "bm-2",
                "Park",
                "",
                35.685,
                139.752,
                1700000001234L);

        String json = JsonCodec.encodeBookmarks(Arrays.asList(item1, item2));
        assertTrue(json.contains("\\\"Main\\\""));
        assertTrue(json.contains("\\n"));
        assertTrue(json.contains("\\t"));
        assertTrue(json.contains("\\\\slash"));
        assertTrue(json.contains("\\r"));
        assertTrue(json.contains("\\u0007"));

        List<BookmarkItem> decoded = JsonCodec.decodeBookmarks(json);
        assertEquals(2, decoded.size());
        assertEquals(item1, decoded.get(0));
        assertEquals(item2, decoded.get(1));
    }

    @Test
    public void bookmarks_emptyInputsReturnEmptyList() {
        assertEquals("[]", JsonCodec.encodeBookmarks(Collections.<BookmarkItem>emptyList()));
        assertEquals("[]", JsonCodec.encodeBookmarks(null));
        assertTrue(JsonCodec.decodeBookmarks(null).isEmpty());
        assertTrue(JsonCodec.decodeBookmarks("  ").isEmpty());
        assertTrue(JsonCodec.decodeBookmarks("[]").isEmpty());
    }

    @Test
    public void stringMapAndList_roundTrip() {
        Map<String, String> prefs = new LinkedHashMap<String, String>();
        prefs.put("theme", "pocket_light");
        prefs.put("routing_mode", "bicycle");
        prefs.put("last_query", "\u6e0b\u8c37\u99c5");

        String prefsJson = JsonCodec.encodeStringMap(prefs);
        Map<String, String> decodedPrefs = JsonCodec.decodeStringMap(prefsJson);
        assertEquals(prefs, decodedPrefs);

        List<String> history = Arrays.asList("\u6771\u4eac\u99c5", "Ueno Park", "A\\B\"C");
        String historyJson = JsonCodec.encodeStringList(history);
        assertEquals(history, JsonCodec.decodeStringList(historyJson));
    }

    @Test
    public void parse_primitivesNestedAndUnicodeEscapes() {
        String raw = "{\"ok\":true,\"no\":false,\"nil\":null,\"int\":-42,\"num\":3.5e2,"
                + "\"text\":\"\\u6771\\u4EAC\\/path\",\"arr\":[1,2,\"three\"]}";
        Map<String, Object> map = JsonCodec.parseObject(raw);
        assertEquals(Boolean.TRUE, map.get("ok"));
        assertEquals(Boolean.FALSE, map.get("no"));
        assertNull(map.get("nil"));
        assertEquals(Long.valueOf(-42L), map.get("int"));
        assertEquals(350.0, ((Number) map.get("num")).doubleValue(), 1e-9);
        assertEquals("\u6771\u4eac/path", map.get("text"));

        @SuppressWarnings("unchecked")
        List<Object> arr = (List<Object>) map.get("arr");
        assertEquals(3, arr.size());
        assertEquals("three", arr.get(2));
    }

    @Test(expected = IllegalArgumentException.class)
    public void parse_rejectsTrailingComma() {
        JsonCodec.parse("[1, 2, ]");
    }

    @Test(expected = IllegalArgumentException.class)
    public void parse_rejectsLeadingZeroNumber() {
        JsonCodec.parse("{\"n\": 01}");
    }

    @Test(expected = IllegalArgumentException.class)
    public void parse_rejectsTrailingGarbage() {
        JsonCodec.parse("{} extra");
    }

    @Test(expected = IllegalArgumentException.class)
    public void parse_rejectsUnterminatedString() {
        JsonCodec.parse("[\"abc]");
    }

    @Test(expected = IllegalArgumentException.class)
    public void decodeBookmarks_rejectsMissingCoordinates() {
        JsonCodec.decodeBookmarks("[{\"id\":\"1\",\"name\":\"x\"}]");
    }

    @Test
    public void decodeBookmarks_rescuesValidItemsWhenOneElementIsMalformed() {
        String mixedJson = "["
                + "{\"id\":\"bad-1\",\"name\":\"Out of range\",\"lat\":95.0,\"lon\":139.0,\"createdAt\":1},"
                + "\"not-an-object\","
                + "{\"id\":\"ok-1\",\"name\":\"Tokyo\",\"note\":\"Valid\",\"lat\":35.68,\"lon\":139.76,\"createdAt\":2}"
                + "]";
        List<BookmarkItem> rescued = JsonCodec.decodeBookmarks(mixedJson);
        assertEquals(1, rescued.size());
        assertEquals("ok-1", rescued.get(0).getId());
        assertEquals("Tokyo", rescued.get(0).getName());
    }

    @Test
    public void bookmarkCoordinates_rejectNonFiniteAndOutOfBounds() {
        assertFalse(BookmarkItem.isValidCoordinate(Double.NaN, 139.0));
        assertFalse(BookmarkItem.isValidCoordinate(Double.POSITIVE_INFINITY, 139.0));
        assertFalse(BookmarkItem.isValidCoordinate(90.0001, 139.0));
        assertFalse(BookmarkItem.isValidCoordinate(-90.0001, 139.0));
        assertFalse(BookmarkItem.isValidCoordinate(35.0, 180.0001));
        assertFalse(BookmarkItem.isValidCoordinate(35.0, -180.0001));
        assertTrue(BookmarkItem.isValidCoordinate(-90.0, 180.0));
    }

    @Test(expected = IllegalArgumentException.class)
    public void decodeBookmarks_rejectsWhenAllEntriesHaveInvalidCoordinates() {
        JsonCodec.decodeBookmarks("[{\"id\":\"bad\",\"name\":\"Bad\",\"lat\":91.0,\"lon\":0.0}]");
    }
}
