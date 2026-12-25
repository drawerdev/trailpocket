// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The list of Japan's prefecture maps, read from {@code assets/maps/prefectures.tsv}: slug, MB
 * (0 when unknown), region, Japanese name and English name, tab separated, north to south.
 */
public final class PrefectureMaps {

    private static final String URL_BASE =
            "https://github.com/drawerdev/trailpocket-maps/releases/latest/download/";

    private static final List<String> REGIONS = Arrays.asList(
            "hokkaido", "tohoku", "kanto", "chubu", "kansai", "chugoku", "shikoku", "kyushu");

    private static final Pattern SLUG = Pattern.compile("[0-9]{2}i?_[a-z]+(_[a-z]+)*");

    /** One prefecture map. */
    public static final class Prefecture {
        public final String slug;
        public final int megabytes;
        public final String region;
        public final String nameJa;
        public final String nameEn;

        Prefecture(String slug, int megabytes, String region, String nameJa, String nameEn) {
            this.slug = slug;
            this.megabytes = megabytes;
            this.region = region;
            this.nameJa = nameJa;
            this.nameEn = nameEn;
        }

        public String url() {
            return URL_BASE + slug + ".map";
        }
    }

    private final List<Prefecture> prefectures;

    private PrefectureMaps(List<Prefecture> prefectures) {
        this.prefectures = prefectures;
    }

    public static PrefectureMaps parse(BufferedReader reader) throws IOException {
        List<Prefecture> out = new ArrayList<Prefecture>();
        String line;
        while ((line = reader.readLine()) != null) {
            String[] fields = line.split("\t", -1);
            if (fields.length != 5 || !SLUG.matcher(fields[0]).matches()
                    || !REGIONS.contains(fields[2]) || fields[3].isEmpty() || fields[4].isEmpty()) {
                continue;
            }
            int megabytes;
            try {
                megabytes = Integer.parseInt(fields[1]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (megabytes < 0) {
                continue;
            }
            out.add(new Prefecture(fields[0], megabytes, fields[2], fields[3], fields[4]));
        }
        return new PrefectureMaps(out);
    }

    public List<Prefecture> all() {
        return new ArrayList<Prefecture>(prefectures);
    }

    /** Region keys, in the order of the file. */
    public List<String> regions() {
        List<String> out = new ArrayList<String>();
        for (Prefecture prefecture : prefectures) {
            if (!out.contains(prefecture.region)) {
                out.add(prefecture.region);
            }
        }
        return out;
    }

    public List<Prefecture> of(String region) {
        List<Prefecture> out = new ArrayList<Prefecture>();
        for (Prefecture prefecture : prefectures) {
            if (prefecture.region.equals(region)) {
                out.add(prefecture);
            }
        }
        return out;
    }
}
