// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.location.GpsSatellite;
import android.location.GpsStatus;
import android.location.LocationManager;

/**
 * Satellite counts from GpsStatus, for Android 4.4 to 6.0 (API 19 to 23). Used only below API 24,
 * where GnssStatus does not exist. The listener runs on the thread that registered it, which must
 * have a Looper (the main thread here).
 */
@SuppressWarnings("deprecation")
public final class Api19GpsStatus {
    private Api19GpsStatus() {
    }

    static Object register(final LocationManager lm, final SatelliteStatus.Listener listener) {
        GpsStatus.Listener gpsListener = new GpsStatus.Listener() {
            private GpsStatus reuse;

            @Override
            public void onGpsStatusChanged(int event) {
                if (event == GpsStatus.GPS_EVENT_STOPPED) {
                    listener.onSatellitesUnknown();
                    return;
                }
                if (event != GpsStatus.GPS_EVENT_SATELLITE_STATUS) {
                    return;
                }
                try {
                    reuse = lm.getGpsStatus(reuse);
                } catch (SecurityException e) {
                    return;
                }
                if (reuse == null) {
                    return;
                }
                int used = 0;
                int visible = 0;
                for (GpsSatellite sat : reuse.getSatellites()) {
                    if (sat.getSnr() > 0f) {
                        visible++;
                    }
                    if (sat.usedInFix()) {
                        used++;
                    }
                }
                listener.onSatellites(used, visible);
            }
        };
        try {
            if (lm.addGpsStatusListener(gpsListener)) {
                return gpsListener;
            }
        } catch (SecurityException e) {
            // No precise location permission.
        }
        return null;
    }

    static void unregister(LocationManager lm, Object token) {
        if (token instanceof GpsStatus.Listener) {
            lm.removeGpsStatusListener((GpsStatus.Listener) token);
        }
    }
}
