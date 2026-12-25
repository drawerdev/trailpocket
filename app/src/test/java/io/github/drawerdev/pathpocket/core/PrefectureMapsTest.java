// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class PrefectureMapsTest {

    @Test
    public void brokenLinesAreSkipped() throws IOException {
        String list = "01_hokkaido\t0\thokkaido\t北海道\tHokkaido\n"
                + "\n"
                + "13_tokyo\t207\tkanto\t東京都\tTokyo\n"
                + "14_kanagawa\tmany\tkanto\t神奈川県\tKanagawa\n"
                + "15_niigata\t-1\tchubu\t新潟県\tNiigata\n"
                + "16_toyama\t10\tnowhere\t富山県\tToyama\n"
                + "../evil\t10\tkanto\tX\tX\n"
                + "17_ishikawa\t10\tchubu\t石川県\n";
        PrefectureMaps maps = PrefectureMaps.parse(new BufferedReader(new StringReader(list)));
        assertEquals(2, maps.all().size());
        assertEquals("[hokkaido, kanto]", maps.regions().toString());
        PrefectureMaps.Prefecture tokyo = maps.of("kanto").get(0);
        assertEquals(207, tokyo.megabytes);
        assertEquals("https://github.com/drawerdev/trailpocket-maps/releases/latest/download/13_tokyo.map",
                tokyo.url());
    }

    @Test
    public void theAssetHasEveryPrefecture() throws IOException {
        // Unit tests run in the module directory.
        BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream("src/main/assets/maps/prefectures.tsv"), "UTF-8"));
        PrefectureMaps maps;
        try {
            maps = PrefectureMaps.parse(reader);
        } finally {
            reader.close();
        }
        assertEquals(48, maps.all().size());
        assertEquals("[hokkaido, tohoku, kanto, chubu, kansai, chugoku, shikoku, kyushu]",
                maps.regions().toString());
        Set<String> slugs = new HashSet<String>();
        for (PrefectureMaps.Prefecture prefecture : maps.all()) {
            assertTrue(prefecture.slug, prefecture.slug.matches("[0-9]{2}i?_[a-z_]+"));
            slugs.add(prefecture.slug);
        }
        assertEquals(48, slugs.size());
        assertTrue(slugs.contains("13_tokyo_islands"));
    }
}
