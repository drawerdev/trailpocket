// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The list of maps by country, read from {@code assets/maps/world.tsv}: path, MB, country code
 * (empty when not of one country) and English name, tab separated. A path ending in "/" only
 * names a country that has no map of the whole.
 */
public final class WorldMaps {

    /** One map file. */
    public static final class Entry {
        public final String path;
        public final int megabytes;
        public final String code;
        public final String name;

        Entry(String path, int megabytes, String code, String name) {
            this.path = path;
            this.megabytes = megabytes;
            this.code = code;
            this.name = name;
        }
    }

    /** One line of a continent: a country, or a map that is of no one country. */
    public static final class Country {
        public final String continent;
        public final String code;
        public final String label;
        /** The map of the whole country when there is one first, then the others by name. */
        public final List<Entry> files;
        /** The map of the whole of a divided country, or {@code null}. */
        public final Entry whole;

        Country(String continent, String code, String label, List<Entry> files, Entry whole) {
            this.continent = continent;
            this.code = code;
            this.label = label;
            this.files = files;
            this.whole = whole;
        }
    }

    /** Country names in the device's language. */
    public interface Names {
        String countryName(String code);
    }

    private final List<Entry> entries;
    private final Map<String, String> englishNames = new LinkedHashMap<String, String>();

    private WorldMaps(List<Entry> entries) {
        this.entries = entries;
    }

    public static WorldMaps parse(BufferedReader reader) throws IOException {
        List<Entry> maps = new ArrayList<Entry>();
        List<Entry> countryRows = new ArrayList<Entry>();
        String line;
        while ((line = reader.readLine()) != null) {
            String[] fields = line.split("\t", -1);
            if (fields.length != 4 || fields[0].indexOf('/') < 0) {
                continue;
            }
            int megabytes;
            try {
                megabytes = Integer.parseInt(fields[1]);
            } catch (NumberFormatException e) {
                continue;
            }
            Entry entry = new Entry(fields[0], megabytes, fields[2], fields[3]);
            (entry.path.endsWith("/") ? countryRows : maps).add(entry);
        }
        WorldMaps world = new WorldMaps(maps);
        for (Entry row : countryRows) {
            world.englishNames.put(continentOf(row.path) + "/" + row.code, row.name);
        }
        return world;
    }

    private static String continentOf(String path) {
        return path.substring(0, path.indexOf('/'));
    }

    /** Continent folder names, in the order of the file. */
    public List<String> continents() {
        List<String> out = new ArrayList<String>();
        for (Entry entry : entries) {
            String continent = continentOf(entry.path);
            if (!out.contains(continent)) {
                out.add(continent);
            }
        }
        return out;
    }

    /** The countries of a continent, ordered by the name shown. */
    public List<Country> countries(String continent, Names names, Locale locale) {
        Map<String, List<Entry>> groups = new LinkedHashMap<String, List<Entry>>();
        for (Entry entry : entries) {
            if (!continent.equals(continentOf(entry.path))) {
                continue;
            }
            String key = entry.code.isEmpty() ? entry.path : entry.code;
            List<Entry> group = groups.get(key);
            if (group == null) {
                group = new ArrayList<Entry>();
                groups.put(key, group);
            }
            group.add(entry);
        }
        final Collator collator = Collator.getInstance(locale);
        List<Country> out = new ArrayList<Country>();
        for (List<Entry> files : groups.values()) {
            out.add(country(continent, files, names, collator));
        }
        Collections.sort(out, new Comparator<Country>() {
            @Override
            public int compare(Country a, Country b) {
                return collator.compare(a.label, b.label);
            }
        });
        return out;
    }

    private Country country(String continent, List<Entry> files, Names names,
            final Collator collator) {
        String code = files.get(0).code;
        Entry whole = null;
        for (Entry entry : files) {
            String folder = entry.path.substring(0, entry.path.length() - ".map".length()) + "/";
            for (Entry other : files) {
                if (other.path.startsWith(folder)) {
                    whole = entry;
                }
            }
        }
        final Entry first = whole;
        List<Entry> sorted = new ArrayList<Entry>(files);
        Collections.sort(sorted, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                if (a == first || b == first) {
                    return a == b ? 0 : (a == first ? -1 : 1);
                }
                return collator.compare(a.name, b.name);
            }
        });
        String label = code.isEmpty() ? "" : names.countryName(code);
        if (label == null || label.isEmpty() || label.equals(code)) {
            String english = englishNames.get(continent + "/" + code);
            label = english != null ? english : (whole != null ? whole.name : sorted.get(0).name);
        }
        return new Country(continent, code, label, sorted, whole);
    }

    /** The country of a device, on every continent that has it. */
    public List<Country> countriesOf(String code, Names names, Locale locale) {
        List<Country> out = new ArrayList<Country>();
        if (code == null || code.isEmpty()) {
            return out;
        }
        for (String continent : continents()) {
            for (Country country : countries(continent, names, locale)) {
                if (code.equalsIgnoreCase(country.code)) {
                    out.add(country);
                }
            }
        }
        return out;
    }
}
