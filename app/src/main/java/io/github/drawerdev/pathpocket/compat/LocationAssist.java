// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.content.Context;
import android.location.LocationManager;

/**
 * Best-effort A-GPS extra command trigger isolated for clean permission/API guarding.
 */
public final class LocationAssist {

    private LocationAssist() {
    }

    /**
     * Triggers system A-GPS XTRA and time injection hints on best-effort basis without requiring
     * any app-level network permission.
     *
     * @return {@code true} if the LocationManager accepted at least one assist command
     */
    public static boolean triggerAgpsAssist(Context context) {
        if (context == null) {
            return false;
        }
        try {
            Object raw = context.getApplicationContext().getSystemService(Context.LOCATION_SERVICE);
            if (!(raw instanceof LocationManager)) {
                return false;
            }
            LocationManager lm = (LocationManager) raw;
            boolean accepted = false;
            try {
                accepted |= lm.sendExtraCommand(LocationManager.GPS_PROVIDER, "force_xtra_injection", null);
            } catch (Throwable ignored) {
            }
            try {
                accepted |= lm.sendExtraCommand(LocationManager.GPS_PROVIDER, "force_time_injection", null);
            } catch (Throwable ignored) {
            }
            return accepted;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
