// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.annotation.TargetApi;
import android.location.LocationListener;
import android.location.LocationManager;
import android.location.LocationRequest;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.Executor;

/** Location updates with "high accuracy" quality on Android 12 and newer (API 31+). */
@TargetApi(Build.VERSION_CODES.S)
public final class Api31LocationRequest {
    private Api31LocationRequest() {
    }

    /** @return false when the provider may not be used (SecurityException); the caller moves on. */
    public static boolean requestHighAccuracy(LocationManager lm, String provider, long intervalMs,
            float minDistanceM, LocationListener listener, Looper looper) {
        LocationRequest request = new LocationRequest.Builder(intervalMs)
                .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                .setMinUpdateDistanceMeters(minDistanceM)
                .build();
        final Handler handler = new Handler(looper);
        Executor executor = new Executor() {
            @Override
            public void execute(Runnable command) {
                handler.post(command);
            }
        };
        try {
            lm.requestLocationUpdates(provider, request, executor, listener);
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }
}
