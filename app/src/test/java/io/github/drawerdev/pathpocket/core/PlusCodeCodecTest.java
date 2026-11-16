// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link PlusCodeCodec}.
 */
public class PlusCodeCodecTest {

    @Test
    public void encodeAndParseFullPlusCode_roundTripsNearTokyoStation() {
        double tokyoLat = 35.681236;
        double tokyoLon = 139.767125;
        String code = PlusCodeCodec.encode(tokyoLat, tokyoLon);
        assertTrue(code.startsWith("8Q7X"));
        assertTrue(code.contains("+"));

        PlusCodeCodec.ParsedCoordinate parsed = PlusCodeCodec.parseLocationQuery(code, 0.0, 0.0, false);
        assertNotNull(parsed);
        assertTrue(parsed.plusCode);
        assertFalse(parsed.shortPlusCode);
        assertEquals(tokyoLat, parsed.lat, 0.0005);
        assertEquals(tokyoLon, parsed.lon, 0.0005);
    }

    @Test
    public void parseLocationQuery_recoversShortPlusCodeWithReferenceLocation() {
        double tokyoLat = 35.681236;
        double tokyoLon = 139.767125;
        String full = PlusCodeCodec.encode(tokyoLat, tokyoLon);
        String shortCode = full.substring(4); // drop 4-char area prefix

        PlusCodeCodec.ParsedCoordinate recovered = PlusCodeCodec.parseLocationQuery(
                shortCode, 35.6800, 139.7650, true);
        assertNotNull(recovered);
        assertTrue(recovered.plusCode);
        assertTrue(recovered.shortPlusCode);
        assertEquals(tokyoLat, recovered.lat, 0.001);
        assertEquals(tokyoLon, recovered.lon, 0.001);

        // Short Plus Code without a reference location cannot resolve.
        assertNull(PlusCodeCodec.parseLocationQuery(shortCode, 0.0, 0.0, false));
    }

    @Test
    public void parseLocationQuery_parsesDecimalDmsAndGeoUri() {
        PlusCodeCodec.ParsedCoordinate dec = PlusCodeCodec.parseLocationQuery(
                "35.68124, 139.76713", 0.0, 0.0, false);
        assertNotNull(dec);
        assertFalse(dec.plusCode);
        assertEquals(35.68124, dec.lat, 1e-5);
        assertEquals(139.76713, dec.lon, 1e-5);

        PlusCodeCodec.ParsedCoordinate dms = PlusCodeCodec.parseLocationQuery(
                "35°40'52\"N 139°46'02\"E", 0.0, 0.0, false);
        assertNotNull(dms);
        assertEquals(35.6811, dms.lat, 0.001);
        assertEquals(139.7672, dms.lon, 0.001);

        PlusCodeCodec.ParsedCoordinate geo = PlusCodeCodec.parseLocationQuery(
                "geo:35.6895,139.6917?q=Shinjuku", 0.0, 0.0, false);
        assertNotNull(geo);
        assertEquals(35.6895, geo.lat, 1e-4);
        assertEquals(139.6917, geo.lon, 1e-4);

        // Reject out-of-range coordinates or plain text queries.
        assertNull(PlusCodeCodec.parseLocationQuery("95.0, 139.7", 0.0, 0.0, false));
        assertNull(PlusCodeCodec.parseLocationQuery("Shinjuku Station", 35.68, 139.76, true));
    }

    @Test
    public void parseLocationQuery_acceptsWhatAJapaneseKeyboardTypes() {
        // Full-width digits, period and comma, as the VFD 200 keyboard typed them.
        PlusCodeCodec.ParsedCoordinate full = PlusCodeCodec.parseLocationQuery(
                "３３．８４，１３３．１０", 0.0, 0.0, false);
        assertNotNull(full);
        assertEquals(33.84, full.lat, 1e-9);
        assertEquals(133.10, full.lon, 1e-9);

        // Ideographic comma and ideographic space.
        PlusCodeCodec.ParsedCoordinate touten = PlusCodeCodec.parseLocationQuery(
                "35.6812、　139.7671", 0.0, 0.0, false);
        assertNotNull(touten);
        assertEquals(139.7671, touten.lon, 1e-9);

        // Full-width minus and the minus sign.
        PlusCodeCodec.ParsedCoordinate south = PlusCodeCodec.parseLocationQuery(
                "－33.86, 151.21", 0.0, 0.0, false);
        assertNotNull(south);
        assertEquals(-33.86, south.lat, 1e-9);
        assertEquals(-33.86, PlusCodeCodec.parseLocationQuery("−33.86, 151.21", 0.0, 0.0, false).lat, 1e-9);

        // Full-width Plus Code.
        String ascii = PlusCodeCodec.encode(35.6812, 139.7671, 10);
        StringBuilder wide = new StringBuilder();
        for (int i = 0; i < ascii.length(); i++) {
            wide.append((char) (ascii.charAt(i) + 0xFEE0));
        }
        PlusCodeCodec.ParsedCoordinate code = PlusCodeCodec.parseLocationQuery(wide.toString(), 0.0, 0.0, false);
        assertNotNull(code);
        assertTrue(code.plusCode);
        assertEquals(35.6812, code.lat, 0.001);
    }
}
