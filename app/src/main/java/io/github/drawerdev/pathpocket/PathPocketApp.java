// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket;

import android.app.Application;

import org.mapsforge.map.android.graphics.AndroidGraphicFactory;

import io.github.drawerdev.pathpocket.data.CrashLogger;
import io.github.drawerdev.pathpocket.map.MapCanvasController;

public class PathPocketApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashLogger.install(this);
        MapCanvasController.configureMapsforgeParameters(this);
        AndroidGraphicFactory.createInstance(this);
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
