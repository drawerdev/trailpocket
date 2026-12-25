// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.data;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import java.util.Locale;

/**
 * The language chosen in Settings. "Automatic" leaves the phone's language alone; the other two
 * set the default locale (place names, search, voice) and wrap contexts (strings).
 */
public final class AppLanguage {
    public static final String AUTO = "auto";
    public static final String JAPANESE = "ja";
    public static final String ENGLISH = "en";

    /** Whether the default locale is one we set, and so has to be put back for "automatic". */
    private static boolean overridden;

    private AppLanguage() {
    }

    /** The locale to use for a setting; the phone's own, country included, when it fits. */
    static Locale resolve(String setting, Locale device) {
        if (JAPANESE.equals(setting)) {
            return JAPANESE.equals(device.getLanguage()) ? device : Locale.JAPAN;
        }
        if (ENGLISH.equals(setting)) {
            return ENGLISH.equals(device.getLanguage()) ? device : Locale.US;
        }
        return device;
    }

    /** The phone's locale, whatever the app's language is. */
    @SuppressWarnings("deprecation")
    public static Locale deviceLocale() {
        return Resources.getSystem().getConfiguration().locale;
    }

    public static String deviceCountry() {
        return deviceLocale().getCountry();
    }

    /**
     * Brings the default locale in line with the setting.
     *
     * @return the chosen locale, or null for "automatic"
     */
    public static synchronized Locale apply(Context context) {
        String setting = AppPrefs.getLanguage(context);
        if (AUTO.equals(setting)) {
            if (overridden) {
                Locale.setDefault(deviceLocale());
                overridden = false;
            }
            return null;
        }
        Locale locale = resolve(setting, deviceLocale());
        Locale.setDefault(locale);
        overridden = true;
        return locale;
    }

    /** For attachBaseContext: a context whose strings are in the chosen language. */
    public static Context wrap(Context base) {
        Locale locale = apply(base);
        return locale == null ? base : localized(base, locale);
    }

    public static Context localized(Context base, Locale locale) {
        Configuration override = new Configuration();
        // Zero means "not overridden"; the default of 1 would undo the user's font size.
        override.fontScale = 0f;
        override.setLocale(locale);
        return base.createConfigurationContext(override);
    }
}
