// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.location.LocationManager;
import android.os.Handler;

/**
 * How many satellites GPS sees and uses, on every API level: GnssStatus on Android 7.0 and newer
 * (API 24+), GpsStatus before. Needs precise location permission; without it nothing is reported.
 */
public final class SatelliteStatus {
    /** Receives satellite counts on the handler's thread. */
    public interface Listener {
        /**
         * @param used    satellites used in the last fix
         * @param visible satellites with a signal
         */
        void onSatellites(int used, int visible);

        /** GPS stopped (switched off, or nobody asks it); the counts are no longer known. */
        void onSatellitesUnknown();
    }

    private SatelliteStatus() {
    }

    /** @return a token for {@link #unregister}, or null if the counts cannot be had */
    public static Object register(LocationManager lm, Listener listener, Handler handler) {
        if (lm == null || listener == null) {
            return null;
        }
        try {
            if (ApiCompat.isAtLeast(24)) {
                return Api24GnssStatus.register(lm, listener, handler);
            }
            return Api19GpsStatus.register(lm, listener);
        } catch (SecurityException e) {
            return null;
        } catch (Throwable e) {
            return null;
        }
    }

    public static void unregister(LocationManager lm, Object token) {
        if (lm == null || token == null) {
            return;
        }
        try {
            if (ApiCompat.isAtLeast(24)) {
                Api24GnssStatus.unregister(lm, token);
            } else {
                Api19GpsStatus.unregister(lm, token);
            }
        } catch (Throwable ignored) {
        }
    }
}
