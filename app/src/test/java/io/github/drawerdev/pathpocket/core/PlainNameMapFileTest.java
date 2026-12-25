// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class PlainNameMapFileTest {

    @Test
    public void languageMarkIsRemoved() {
        assertEquals("Naka-don", PlainNameMapFile.withoutLanguageMark("en\bNaka-don"));
    }

    @Test
    public void otherNamesStayAsTheyAre() {
        assertEquals("\u6771\u4eac", PlainNameMapFile.withoutLanguageMark("\u6771\u4eac"));
        assertEquals("en Naka", PlainNameMapFile.withoutLanguageMark("en Naka"));
        assertNull(PlainNameMapFile.withoutLanguageMark(null));
    }

    private static final String OKACHIMACHI = "\u5fa1\u5f92\u753a\ren\bOkachimachi\rja\b\u304a\u304b\u3061\u307e\u3061";

    @Test
    public void theDeviceLanguageNameComesFirst() {
        assertEquals("Okachimachi", PlainNameMapFile.localizedName(OKACHIMACHI, "en"));
        assertEquals("Muenchen", PlainNameMapFile.localizedName("M\u00fcnchen\rde\bMuenchen", "de"));
        assertEquals("Jerusalem", PlainNameMapFile.localizedName("x\rhe\bJerusalem", "iw"));
        assertEquals("\u81fa\u5317",
                PlainNameMapFile.localizedName("Taipei\rzh-Hant\b\u81fa\u5317", "zh"));
    }

    @Test
    public void englishStandsInOnlyForLatinReadersOfOtherScripts() {
        assertEquals("Okachimachi", PlainNameMapFile.localizedName(OKACHIMACHI, "fr"));
        assertEquals("\u5fa1\u5f92\u753a", PlainNameMapFile.localizedName(OKACHIMACHI, "ko"));
        assertEquals("M\u00fcnchen", PlainNameMapFile.localizedName("M\u00fcnchen\ren\bMunich", "fr"));
        assertEquals("\u5fa1\u5f92\u753a", PlainNameMapFile.localizedName("\u5fa1\u5f92\u753a\rde\bX", "fr"));
    }

    @Test
    public void japaneseDeviceKeepsNamesInJapanAsOnTheSigns() {
        assertEquals("\u5fa1\u5f92\u753a", PlainNameMapFile.localizedName(OKACHIMACHI, "ja"));
        assertEquals("\u30bb\u30d6\u30f3", PlainNameMapFile.localizedName(
                "\u30bb\u30d6\u30f3\rja\b\u3079\u3064\u306e\u540d", "ja"));
        assertEquals("ENEOS", PlainNameMapFile.localizedName(
                "ENEOS\rja\b\u30a8\u30cd\u30aa\u30b9", "ja"));
    }

    @Test
    public void japaneseDeviceGetsAReadableNameForOtherLetters() {
        String nicosia = "\u039b\u03b5\u03c5\u03ba\u03c9\u03c3\u03af\u03b1\ren\bNicosia";
        assertEquals("Nicosia", PlainNameMapFile.localizedName(nicosia, "ja"));
        assertEquals("\u30cb\u30b3\u30b7\u30a2", PlainNameMapFile.localizedName(
                nicosia + "\rja\b\u30cb\u30b3\u30b7\u30a2", "ja"));
    }

    @Test
    public void originalAndNameWithOnlyEnglish() {
        assertEquals("\u5fa1\u5f92\u753a", PlainNameMapFile.originalName(OKACHIMACHI));
        assertEquals("Naka", PlainNameMapFile.originalName("en\bNaka"));
        assertEquals("Naka", PlainNameMapFile.localizedName("en\bNaka", "ja"));
        assertEquals("Naka", PlainNameMapFile.localizedName("en\bNaka", "en"));
    }
}
