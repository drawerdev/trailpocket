// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.data;

import android.content.Context;
import android.content.SharedPreferences;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.UiButtonSize;

public final class AppPrefs {
    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";
    public static final String THEME_EINK = "eink";

    private static final String PREFS_NAME = "pathpocket_prefs";
    private static final String KEY_VOICE = "voice_guidance";
    private static final String KEY_DARK = "dark_theme";
    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String KEY_VOLUME_ZOOM = "volume_zoom";
    private static final String KEY_FAST = "fast_route";
    private static final String KEY_RECORD_GPX = "record_gpx";
    private static final String KEY_LAST_LAT = "last_lat";
    private static final String KEY_LAST_LON = "last_lon";
    private static final String KEY_LAST_ZOOM = "last_zoom";
    private static final String KEY_MODE = "travel_mode";
    private static final String KEY_SPOTLIGHT_PROFILE = "spotlight_profile";
    private static final String KEY_BUTTON_SIZE = "button_size";
    private static final String KEY_DISTANCE_UNIT = "distance_unit";
    private static final String KEY_LANGUAGE = "app_language";

    private AppPrefs() {
    }

    private static SharedPreferences prefs(Context context) {
        // There is no application context yet while the Application attaches its base context.
        Context app = context.getApplicationContext();
        return (app != null ? app : context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getLanguage(Context context) {
        return prefs(context).getString(KEY_LANGUAGE, AppLanguage.AUTO);
    }

    public static void setLanguage(Context context, String language) {
        prefs(context).edit().putString(KEY_LANGUAGE, language).apply();
    }

    public static String getDistanceUnit(Context context) {
        return prefs(context).getString(KEY_DISTANCE_UNIT, GeoMath.UNIT_AUTO);
    }

    public static void setDistanceUnit(Context context, String unit) {
        prefs(context).edit().putString(KEY_DISTANCE_UNIT, unit).apply();
        applyDistanceUnit(context);
    }

    /** Tells the formatter which unit to use, from the setting and the device's country. */
    public static void applyDistanceUnit(Context context) {
        GeoMath.setImperial(GeoMath.useMiles(
                getDistanceUnit(context), AppLanguage.deviceCountry()));
    }

    public static boolean isVoiceGuidanceEnabled(Context context) {
        return prefs(context).getBoolean(KEY_VOICE, true);
    }

    public static void setVoiceGuidanceEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_VOICE, enabled).apply();
    }

    public static String getThemeMode(Context context) {
        SharedPreferences sp = prefs(context);
        if (sp.contains(KEY_THEME_MODE)) {
            String mode = sp.getString(KEY_THEME_MODE, THEME_LIGHT);
            if (THEME_DARK.equals(mode) || THEME_EINK.equals(mode)) {
                return mode;
            }
            return THEME_LIGHT;
        }
        return sp.getBoolean(KEY_DARK, false) ? THEME_DARK : THEME_LIGHT;
    }

    public static void setThemeMode(Context context, String mode) {
        String resolved = THEME_LIGHT;
        if (THEME_DARK.equals(mode) || THEME_EINK.equals(mode)) {
            resolved = mode;
        }
        prefs(context).edit()
                .putString(KEY_THEME_MODE, resolved)
                .putBoolean(KEY_DARK, THEME_DARK.equals(resolved))
                .apply();
    }

    public static boolean isDarkTheme(Context context) {
        return THEME_DARK.equals(getThemeMode(context));
    }

    public static boolean isEinkTheme(Context context) {
        return THEME_EINK.equals(getThemeMode(context));
    }

    public static void setDarkTheme(Context context, boolean dark) {
        setThemeMode(context, dark ? THEME_DARK : THEME_LIGHT);
    }

    public static boolean isVolumeZoomEnabled(Context context) {
        return prefs(context).getBoolean(KEY_VOLUME_ZOOM, true);
    }

    public static void setVolumeZoomEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_VOLUME_ZOOM, enabled).apply();
    }

    public static boolean isFastRoute(Context context) {
        return prefs(context).getBoolean(KEY_FAST, true);
    }

    public static void setFastRoute(Context context, boolean fast) {
        prefs(context).edit().putBoolean(KEY_FAST, fast).apply();
    }

    public static boolean isRecordGpx(Context context) {
        return prefs(context).getBoolean(KEY_RECORD_GPX, false);
    }

    public static void setRecordGpx(Context context, boolean record) {
        prefs(context).edit().putBoolean(KEY_RECORD_GPX, record).apply();
    }

    public static String getTravelMode(Context context) {
        return prefs(context).getString(KEY_MODE, "foot");
    }

    public static void setTravelMode(Context context, String mode) {
        prefs(context).edit().putString(KEY_MODE, mode).apply();
    }

    public static void saveMapPosition(Context context, double lat, double lon, int zoom) {
        prefs(context).edit()
                .putString(KEY_LAST_LAT, Double.toString(lat))
                .putString(KEY_LAST_LON, Double.toString(lon))
                .putInt(KEY_LAST_ZOOM, zoom)
                .apply();
    }

    public static double getLastLat(Context context) {
        try {
            return Double.parseDouble(prefs(context).getString(KEY_LAST_LAT, "35.681236"));
        } catch (NumberFormatException e) {
            return 35.681236;
        }
    }

    public static double getLastLon(Context context) {
        try {
            return Double.parseDouble(prefs(context).getString(KEY_LAST_LON, "139.767125"));
        } catch (NumberFormatException e) {
            return 139.767125;
        }
    }

    public static int getLastZoom(Context context) {
        return prefs(context).getInt(KEY_LAST_ZOOM, 14);
    }

    public static String getSpotlightProfile(Context context) {
        return prefs(context).getString(KEY_SPOTLIGHT_PROFILE,
                io.github.drawerdev.pathpocket.core.SpotlightProfile.PROFILE_AUTO);
    }

    public static void setSpotlightProfile(Context context, String profile) {
        prefs(context).edit().putString(KEY_SPOTLIGHT_PROFILE, profile).apply();
    }

    public static String getButtonSize(Context context) {
        String value = prefs(context).getString(KEY_BUTTON_SIZE, UiButtonSize.SIZE_STANDARD);
        return UiButtonSize.SIZE_COMPACT.equals(value) || UiButtonSize.SIZE_LARGE.equals(value)
                ? value : UiButtonSize.SIZE_STANDARD;
    }

    public static void setButtonSize(Context context, String preset) {
        prefs(context).edit().putString(KEY_BUTTON_SIZE,
                UiButtonSize.SIZE_COMPACT.equals(preset) || UiButtonSize.SIZE_LARGE.equals(preset)
                        ? preset : UiButtonSize.SIZE_STANDARD).apply();
    }
}
