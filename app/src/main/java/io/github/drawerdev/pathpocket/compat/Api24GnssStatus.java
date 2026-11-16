// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.annotation.TargetApi;
import android.location.GnssStatus;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;

/** Satellite counts from GnssStatus (Android 7.0, API 24+). */
@TargetApi(Build.VERSION_CODES.N)
public final class Api24GnssStatus {
    private Api24GnssStatus() {
    }

    @SuppressWarnings("deprecation")
    static Object register(LocationManager lm, final SatelliteStatus.Listener listener, Handler handler) {
        GnssStatus.Callback callback = new GnssStatus.Callback() {
            @Override
            public void onSatelliteStatusChanged(GnssStatus status) {
                int used = 0;
                int visible = 0;
                int n = status.getSatelliteCount();
                for (int i = 0; i < n; i++) {
                    if (status.getCn0DbHz(i) > 0f) {
                        visible++;
                    }
                    if (status.usedInFix(i)) {
                        used++;
                    }
                }
                listener.onSatellites(used, visible);
            }

            @Override
            public void onStopped() {
                listener.onSatellitesUnknown();
            }
        };
        // The Handler form is deprecated from API 30 but is the only one back to API 24.
        try {
            if (lm.registerGnssStatusCallback(callback, handler)) {
                return callback;
            }
        } catch (SecurityException e) {
            // No precise location permission.
        }
        return null;
    }

    static void unregister(LocationManager lm, Object token) {
        if (token instanceof GnssStatus.Callback) {
            lm.unregisterGnssStatusCallback((GnssStatus.Callback) token);
        }
    }
}
