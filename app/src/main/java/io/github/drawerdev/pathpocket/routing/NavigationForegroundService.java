// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.routing;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.compat.Api23Permission;
import io.github.drawerdev.pathpocket.compat.Api26Notification;
import io.github.drawerdev.pathpocket.compat.Api34ForegroundLocation;
import io.github.drawerdev.pathpocket.compat.ApiCompat;
import io.github.drawerdev.pathpocket.data.AppLanguage;
import io.github.drawerdev.pathpocket.ui.MainActivity;

public class NavigationForegroundService extends Service {
    public static final String CHANNEL_ID = "pathpocket_nav_channel";
    private static final int NOTIFICATION_ID = 4101;
    private static final String EXTRA_TEXT = "notif_text";
    private static volatile boolean running;

    public static void start(Context context, String text) {
        if (!hasLocationPermission(context)) {
            return;
        }
        Intent intent = new Intent(context, NavigationForegroundService.class);
        intent.putExtra(EXTRA_TEXT, text);
        try {
            if (ApiCompat.isAtLeast(26)) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (SecurityException ignored) {
        } catch (IllegalStateException ignored) {
        }
    }

    public static void updateTextIfRunning(Context context, String text) {
        if (!running || context == null || !hasLocationPermission(context)) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIFICATION_ID, buildNotification(context, text));
            }
        } catch (Throwable ignored) {
        }
    }

    public static void stop(Context context) {
        running = false;
        try {
            context.stopService(new Intent(context, NavigationForegroundService.class));
        } catch (Throwable ignored) {
        }
    }

    private static boolean hasLocationPermission(Context context) {
        return context != null && (!ApiCompat.isAtLeast(23) || Api23Permission.hasAnyLocationPermission(context));
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLanguage.wrap(newBase));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!hasLocationPermission(this)) {
            running = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        String text = intent != null ? intent.getStringExtra(EXTRA_TEXT) : null;
        if (text == null || text.length() == 0) {
            text = getApplicationContext().getString(R.string.nav_notif_text);
        }
        // The application context, not this: the language may change while the service runs.
        Notification notification = buildNotification(getApplicationContext(), text);
        try {
            if (ApiCompat.isAtLeast(34)) {
                Api34ForegroundLocation.startForegroundLocation(this, NOTIFICATION_ID, notification);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            running = true;
        } catch (SecurityException e) {
            running = false;
            stopSelf();
        } catch (IllegalStateException e) {
            running = false;
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private static Notification buildNotification(Context context, String text) {
        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = ApiCompat.isAtLeast(23) ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent pi = PendingIntent.getActivity(context, 0, openIntent, flags);

        Notification.Builder builder;
        if (ApiCompat.isAtLeast(26)) {
            Api26Notification.ensureChannel(context, CHANNEL_ID, context.getString(R.string.nav_notif_channel));
            builder = Api26Notification.createBuilder(context, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(context);
        }
        builder.setSmallIcon(R.drawable.ic_stat_nav)
                .setContentTitle(context.getString(R.string.nav_notif_title))
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true);
        return builder.build();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        NavigationSession.getInstance(this).stopIfActiveAndSaveOnServiceExit();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
