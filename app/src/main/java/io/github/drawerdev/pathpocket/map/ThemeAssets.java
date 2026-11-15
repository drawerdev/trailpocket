// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.map;

import android.content.Context;

import org.mapsforge.map.android.rendertheme.AssetsRenderTheme;
import org.mapsforge.map.rendertheme.XmlRenderTheme;
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes;

import io.github.drawerdev.pathpocket.data.AppPrefs;

public final class ThemeAssets {
    private ThemeAssets() {
    }

    public static XmlRenderTheme loadTheme(Context context, String themeMode) {
        String filename;
        if (AppPrefs.THEME_DARK.equals(themeMode)) {
            filename = "pocket_dark.xml";
        } else if (AppPrefs.THEME_EINK.equals(themeMode)) {
            filename = "pocket_eink.xml";
        } else {
            filename = "pocket_light.xml";
        }
        try {
            return new AssetsRenderTheme(context.getAssets(), "themes/", filename);
        } catch (Exception e) {
            return MapsforgeThemes.DEFAULT;
        }
    }

    public static XmlRenderTheme loadTheme(Context context, boolean dark) {
        return loadTheme(context, dark ? AppPrefs.THEME_DARK : AppPrefs.THEME_LIGHT);
    }
}
