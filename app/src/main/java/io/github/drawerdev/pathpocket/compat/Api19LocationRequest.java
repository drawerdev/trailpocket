// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Looper;

import java.lang.reflect.Method;

/**
 * Location updates with "high accuracy" quality on Android 4.4 to 11 (API 19 to 30).
 *
 * <p>The plain {@code requestLocationUpdates(provider, minTime, minDistance, ...)} asks the
 * network provider for low power. On some devices (seen on a Qualcomm "IZat" network provider,
 * Android 7.0) the network provider mixes GNSS into its fixes only when asked for high accuracy,
 * and so keeps delivering after Wi-Fi drops. The quality setter is not public before API 31;
 * this uses the same hidden methods as the AndroidX LocationManagerCompat and falls back to the
 * plain call if they are missing or blocked.
 */
public final class Api19LocationRequest {
    /** LocationRequest.ACCURACY_FINE (hidden before API 31). */
    private static final int ACCURACY_FINE = 100;

    private Api19LocationRequest() {
    }

    /** @return true if the high-accuracy request was registered; false means "use the plain call". */
    public static boolean requestHighAccuracy(LocationManager lm, String provider, long intervalMs,
            float minDistanceM, LocationListener listener, Looper looper) {
        try {
            Class<?> requestClass = Class.forName("android.location.LocationRequest");
            Method create = requestClass.getMethod("createFromDeprecatedProvider",
                    String.class, long.class, float.class, boolean.class);
            Object request = create.invoke(null, provider, intervalMs, minDistanceM, false);
            Method setQuality = requestClass.getMethod("setQuality", int.class);
            setQuality.invoke(request, ACCURACY_FINE);
            Method register = LocationManager.class.getMethod("requestLocationUpdates",
                    requestClass, LocationListener.class, Looper.class);
            register.invoke(lm, request, listener, looper);
            return true;
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof SecurityException) {
                throw (SecurityException) cause;
            }
            if (cause instanceof IllegalArgumentException) {
                throw (IllegalArgumentException) cause;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
