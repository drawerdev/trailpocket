// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Locale;

public class AppLanguageTest {
    @Test
    public void automaticKeepsTheDeviceLocale() {
        assertEquals(Locale.GERMANY, AppLanguage.resolve(AppLanguage.AUTO, Locale.GERMANY));
    }

    @Test
    public void sameLanguageAsTheDeviceKeepsItsCountry() {
        assertEquals(Locale.UK, AppLanguage.resolve(AppLanguage.ENGLISH, Locale.UK));
        Locale japaneseInUs = new Locale("ja", "US");
        assertEquals(japaneseInUs, AppLanguage.resolve(AppLanguage.JAPANESE, japaneseInUs));
    }

    @Test
    public void otherLanguageThanTheDevice() {
        assertEquals(Locale.US, AppLanguage.resolve(AppLanguage.ENGLISH, Locale.JAPAN));
        assertEquals(Locale.JAPAN, AppLanguage.resolve(AppLanguage.JAPANESE, Locale.GERMANY));
    }
}
