// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.routing;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.IBinder;
import android.os.TransactionTooLargeException;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import btools.routingapp.IBRouterService;

public final class BRouterClient {
    public static final String BROUTER_PACKAGE = "btools.routingapp";
    public static final String BROUTER_ACTION = "btools.routingapp.IBRouterService";
    public static final String BROUTER_SERVICE_CLASS = "btools.routingapp.BRouterService";

    public static final class RouteResult {
        public final boolean brouterAvailable;
        public final String gpxXml;
        public final String error;
        public final boolean tooLarge;

        public RouteResult(boolean brouterAvailable, String gpxXml, String error) {
            this(brouterAvailable, gpxXml, error, false);
        }

        public RouteResult(boolean brouterAvailable, String gpxXml, String error, boolean tooLarge) {
            this.brouterAvailable = brouterAvailable;
            this.gpxXml = gpxXml;
            this.error = error;
            this.tooLarge = tooLarge;
        }
    }

    private BRouterClient() {
    }

    public static boolean isBRouterInstalled(Context context) {
        PackageManager pm = context.getPackageManager();
        Intent intent = buildServiceIntent();
        List<ResolveInfo> services = pm.queryIntentServices(intent, 0);
        if (services != null && !services.isEmpty()) {
            return true;
        }
        try {
            pm.getPackageInfo(BROUTER_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private static Intent buildServiceIntent() {
        Intent intent = new Intent(BROUTER_ACTION);
        intent.setClassName(BROUTER_PACKAGE, BROUTER_SERVICE_CLASS);
        return intent;
    }

    public static RouteResult calculateRouteBlocking(
            Context context,
            double startLat,
            double startLon,
            double endLat,
            double endLon,
            String vehicleMode,
            boolean fast
    ) {
        if (!isBRouterInstalled(context)) {
            return new RouteResult(false, null, "BRouter not installed");
        }

        final AtomicReference<IBRouterService> serviceHolder = new AtomicReference<IBRouterService>();
        final CountDownLatch bindLatch = new CountDownLatch(1);
        ServiceConnection connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                serviceHolder.set(IBRouterService.Stub.asInterface(service));
                bindLatch.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                serviceHolder.set(null);
            }
        };

        Context appCtx = context.getApplicationContext();
        boolean bound = false;
        try {
            bound = appCtx.bindService(buildServiceIntent(), connection, Context.BIND_AUTO_CREATE);
            if (!bound) {
                return new RouteResult(false, null, "Failed to bind BRouter service");
            }
            if (!bindLatch.await(5, TimeUnit.SECONDS)) {
                return new RouteResult(true, null, "BRouter service bind timed out");
            }
            IBRouterService service = serviceHolder.get();
            if (service == null) {
                return new RouteResult(true, null, "BRouter service unavailable");
            }

            Bundle params = new Bundle();
            params.putDoubleArray("lats", new double[] { startLat, endLat });
            params.putDoubleArray("lons", new double[] { startLon, endLon });
            params.putString("v", "bicycle".equals(vehicleMode) ? "bicycle" : "foot");
            params.putString("fast", fast ? "1" : "0");
            params.putString("turnInstructionFormat", "osmand");
            params.putString("maxRunningTime", "45");

            String response = service.getTrackFromParams(params);
            if (response == null || response.trim().length() == 0) {
                return new RouteResult(true, null, "Empty route response");
            }
            if (response.indexOf("<gpx") < 0) {
                return new RouteResult(true, null, response.trim());
            }
            return new RouteResult(true, response, null);
        } catch (TransactionTooLargeException e) {
            return new RouteResult(true, null, e.getMessage(), true);
        } catch (DeadObjectException e) {
            // Binder reply exceeding ~1MB IPC transaction buffer surfaces as DeadObject/TransactionTooLarge.
            return new RouteResult(true, null, e.getMessage(), true);
        } catch (Exception e) {
            return new RouteResult(true, null, e.getMessage());
        } finally {
            if (bound) {
                try {
                    appCtx.unbindService(connection);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }
}
