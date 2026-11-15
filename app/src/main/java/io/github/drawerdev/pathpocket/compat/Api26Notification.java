// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

@TargetApi(Build.VERSION_CODES.O)
public final class Api26Notification {
    private Api26Notification() {
    }

    public static void ensureChannel(Context context, String channelId, String name) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                channelId,
                name,
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }

    public static Notification.Builder createBuilder(Context context, String channelId) {
        return new Notification.Builder(context, channelId);
    }
}
