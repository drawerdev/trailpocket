// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Locale;

import org.junit.Test;

public class WorldMapsTest {

    private static final String LIST =
            "europe/germany.map\t4000\tDE\tGermany\n"
            + "europe/germany/bayern.map\t700\tDE\tBavaria\n"
            + "europe/germany/berlin.map\t80\tDE\tBerlin\n"
            + "europe/france.map\t4000\tFR\tFrance\n"
            + "europe/gb/\t0\tGB\tUnited Kingdom\n"
            + "europe/great-britain.map\t1500\tGB\tGreat Britain\n"
            + "europe/united-kingdom/wales.map\t90\tGB\tWales\n"
            + "europe/guernsey-jersey.map\t5\t\tGuernsey and Jersey\n"
            + "asia/japan.map\t1600\tJP\tJapan\n";

    private static final WorldMaps.Names CODES = new WorldMaps.Names() {
        @Override
        public String countryName(String code) {
            return code;
        }
    };

    private static WorldMaps parse() throws IOException {
        return WorldMaps.parse(new BufferedReader(new StringReader(LIST)));
    }

    @Test
    public void continentsAndCountriesAreOrderedByTheNameShown() throws IOException {
        assertEquals("[europe, asia]", parse().continents().toString());
        List<WorldMaps.Country> countries = parse().countries("europe", CODES, Locale.US);
        assertEquals(4, countries.size());
        assertEquals("France", countries.get(0).label);
        assertEquals("Germany", countries.get(1).label);
        assertEquals("Guernsey and Jersey", countries.get(2).label);
        assertEquals("United Kingdom", countries.get(3).label);
    }

    @Test
    public void theWholeComesFirstThenRegions() throws IOException {
        WorldMaps.Country germany = parse().countries("europe", CODES, Locale.US).get(1);
        assertEquals("europe/germany.map", germany.whole.path);
        assertEquals("europe/germany.map", germany.files.get(0).path);
        assertEquals("Bavaria", germany.files.get(1).name);
        assertEquals("Berlin", germany.files.get(2).name);
        assertNull(parse().countries("europe", CODES, Locale.US).get(3).whole);
    }

    @Test
    public void deviceLanguageNamesAreUsedAndDeviceCountryIsFound() throws IOException {
        WorldMaps.Names german = new WorldMaps.Names() {
            @Override
            public String countryName(String code) {
                return "DE".equals(code) ? "Deutschland" : "";
            }
        };
        List<WorldMaps.Country> found = parse().countriesOf("de", german, Locale.GERMANY);
        assertEquals(1, found.size());
        assertEquals("Deutschland", found.get(0).label);
        assertEquals(0, parse().countriesOf("BR", german, Locale.GERMANY).size());
        assertEquals(0, parse().countriesOf("", german, Locale.GERMANY).size());
    }
}
