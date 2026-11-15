// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.annotation.TargetApi;
import android.app.Notification;
import android.app.Service;
import android.content.pm.ServiceInfo;
import android.os.Build;

@TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
public final class Api34ForegroundLocation {
    private Api34ForegroundLocation() {
    }

    public static void startForegroundLocation(Service service, int notificationId, Notification notification) {
        service.startForeground(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
    }
}
