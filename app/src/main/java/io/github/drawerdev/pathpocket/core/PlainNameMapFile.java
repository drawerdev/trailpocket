// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.mapsforge.map.reader.MapFile;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * A map file that gives each place the name that suits the device's language and never carries a
 * language mark. A map made for several languages stores a name as
 * "original\ren\bEnglish\rja\b...", and a place with no name of its own but one in English as
 * "en\bName"; MapFile (0.25.0) returns that text as it is.
 */
public final class PlainNameMapFile extends MapFile {

    private static final List<String> LATIN_LANGUAGES = Arrays.asList(
            "af", "az", "br", "bs", "ca", "cs", "cy", "da", "de", "en", "es", "et", "eu", "fi",
            "fil", "fo", "fr", "ga", "gd", "gl", "hr", "hu", "id", "in", "is", "it", "lb", "lt",
            "lv", "ms", "mt", "nb", "nl", "nn", "no", "oc", "pl", "pt", "ro", "sk", "sl", "sq",
            "sv", "sw", "tl", "tr", "uz", "vi", "zu");

    private static final ThreadLocal<Boolean> RAW_NAMES = new ThreadLocal<Boolean>();

    private final String language = Locale.getDefault().getLanguage();

    public PlainNameMapFile(File file) {
        super(file);
    }

    /**
     * While on, names read on this thread come as stored, for a caller that needs the original
     * name too. Other threads, such as the renderer's, are not affected.
     */
    public static void setRawNames(boolean raw) {
        if (raw) {
            RAW_NAMES.set(Boolean.TRUE);
        } else {
            RAW_NAMES.remove();
        }
    }

    @Override
    protected String extractLocalized(String stored) {
        if (stored == null || stored.trim().isEmpty()) {
            return null;
        }
        if (!isMarked(stored) || RAW_NAMES.get() != null) {
            return stored;
        }
        return localizedName(stored, language);
    }

    private static boolean isMarked(String stored) {
        return stored.indexOf('\r') >= 0 || stored.indexOf('\b') >= 0;
    }

    static String withoutLanguageMark(String name) {
        return name == null ? null : name.substring(name.indexOf('\b') + 1);
    }

    /** The name in the place's own language. */
    public static String originalName(String stored) {
        if (stored == null) {
            return null;
        }
        int end = stored.indexOf('\r');
        return withoutLanguageMark(end < 0 ? stored : stored.substring(0, end));
    }

    /**
     * The name to show: the one in {@code language}; else the English one when the language is
     * written in Latin letters and the original is not; else the original. A Japanese device
     * changes only an original in letters used neither in Japan nor in Latin languages, so that
     * places in Japan read as on their signs.
     */
    public static String localizedName(String stored, String language) {
        if (stored == null || !isMarked(stored)) {
            return stored;
        }
        String original = originalName(stored);
        String wanted = modernCode(language);
        boolean japanese = "ja".equals(wanted);
        if (japanese && (hasJapaneseLetter(original) || !hasNonLatinLetter(original))) {
            return original;
        }
        String own = variant(stored, wanted);
        if (own != null) {
            return own;
        }
        if (japanese || LATIN_LANGUAGES.contains(wanted) && hasNonLatinLetter(original)) {
            String english = variant(stored, "en");
            if (english != null) {
                return english;
            }
        }
        return original;
    }

    /** Java still gives the old codes for Hebrew, Indonesian and Yiddish. */
    private static String modernCode(String language) {
        if (language == null) {
            return "";
        }
        String code = language.toLowerCase(Locale.ROOT);
        if ("iw".equals(code)) {
            return "he";
        }
        if ("in".equals(code)) {
            return "id";
        }
        return "ji".equals(code) ? "yi" : code;
    }

    /** The name marked with {@code language}, else with a form of it ("zh-Hant"), else null. */
    private static String variant(String stored, String language) {
        if (language.isEmpty()) {
            return null;
        }
        String form = null;
        int start = 0;
        while (start <= stored.length()) {
            int end = stored.indexOf('\r', start);
            if (end < 0) {
                end = stored.length();
            }
            int mark = stored.indexOf('\b', start);
            if (mark > start && mark < end - 1
                    && stored.regionMatches(true, start, language, 0, language.length())) {
                int after = start + language.length();
                if (after == mark) {
                    return stored.substring(mark + 1, end);
                }
                char next = stored.charAt(after);
                if (form == null && (next == '-' || next == '_')) {
                    form = stored.substring(mark + 1, end);
                }
            }
            start = end + 1;
        }
        return form;
    }

    /** Kana or kanji. */
    private static boolean hasJapaneseLetter(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= 0x3041 && c <= 0x309f) || (c >= 0x30a1 && c <= 0x30fa)
                    || (c >= 0xff66 && c <= 0xff9f) || c == 0x3005 || (c >= 0x3400 && c <= 0x9fff)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNonLatinLetter(String text) {
        for (int i = 0; i < text.length();) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            boolean latin = c < 0x250 || (c >= 0x1e00 && c <= 0x1eff)
                    || (c >= 0xff21 && c <= 0xff5a);
            if (!latin && Character.isLetter(c)) {
                return true;
            }
        }
        return false;
    }
}
