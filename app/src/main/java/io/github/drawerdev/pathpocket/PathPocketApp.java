// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import org.mapsforge.map.android.graphics.AndroidGraphicFactory;

import io.github.drawerdev.pathpocket.data.AppLanguage;
import io.github.drawerdev.pathpocket.data.AppPrefs;
import io.github.drawerdev.pathpocket.data.CrashLogger;
import io.github.drawerdev.pathpocket.map.MapCanvasController;
import io.github.drawerdev.pathpocket.routing.NavigationSession;

import java.util.Locale;

public class PathPocketApp extends Application {
    /** The default locale the running parts of the app were last told about. */
    private Locale appliedLocale;
    /** Resources in the chosen language, built when first asked for; unused for "automatic". */
    private Resources localizedResources;
    private Locale localizedLocale;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        AppLanguage.apply(base);
    }

    /** Strings looked up through the application context follow the chosen language too. */
    @Override
    public synchronized Resources getResources() {
        Locale locale = localizedLocale;
        if (locale == null) {
            return super.getResources();
        }
        if (localizedResources == null) {
            localizedResources = AppLanguage.localized(getBaseContext(), locale).getResources();
        }
        return localizedResources;
    }

    /** Call when the language setting or the device's configuration may have changed. */
    public void refreshLanguage() {
        Locale chosen = AppLanguage.apply(getBaseContext());
        synchronized (this) {
            localizedLocale = chosen;
            localizedResources = null;
        }
        Locale now = Locale.getDefault();
        if (!now.equals(appliedLocale)) {
            appliedLocale = now;
            NavigationSession.onLanguageChanged();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        refreshLanguage();
        CrashLogger.install(this);
        AppPrefs.applyDistanceUnit(this);
        MapCanvasController.configureMapsforgeParameters(this);
        AndroidGraphicFactory.createInstance(this);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Android has just put the default locale back to the device's.
        refreshLanguage();
        // The device's country may have changed.
        AppPrefs.applyDistanceUnit(this);
    }

    @Override
    public void onTerminate() {
        AndroidGraphicFactory.clearResourceMemoryCache();
        super.onTerminate();
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        AndroidGraphicFactory.clearResourceMemoryCache();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_COMPLETE) {
            AndroidGraphicFactory.clearResourceMemoryCache();
        }
    }
}
