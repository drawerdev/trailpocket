// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.routing;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.Toast;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.compat.Api19LocationRequest;
import io.github.drawerdev.pathpocket.compat.Api23Permission;
import io.github.drawerdev.pathpocket.compat.Api31LocationRequest;
import io.github.drawerdev.pathpocket.compat.SatelliteStatus;
import io.github.drawerdev.pathpocket.compat.ApiCompat;
import io.github.drawerdev.pathpocket.core.BookmarkItem;
import io.github.drawerdev.pathpocket.core.Cancellation;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.GpxCodec;
import io.github.drawerdev.pathpocket.core.FixSelector;
import io.github.drawerdev.pathpocket.core.LocationFilter;
import io.github.drawerdev.pathpocket.core.LocationFreshness;
import io.github.drawerdev.pathpocket.core.LocationStatus;
import io.github.drawerdev.pathpocket.core.TrackRecordPolicy;
import io.github.drawerdev.pathpocket.core.TurnCue;
import io.github.drawerdev.pathpocket.data.AppPrefs;
import io.github.drawerdev.pathpocket.data.StorageLocator;

/**
 * Process-scoped navigation state & location session holder surviving Activity rotation
 * and configuration changes.
 */
public final class NavigationSession {
    /** A GPS course older than this is not carried into a new navigation session. */
    private static final long GPS_BEARING_HOLD_MS = 4500L;

    public interface UiListener {
        void onLocationUpdated(
                double lat,
                double lon,
                float accuracyMeters,
                boolean hasBearing,
                float bearingDeg,
                boolean hasSpeed,
                float speedMps,
                long elapsedMs,
                boolean approxWarningNow,
                NavigationEngine.NavUpdate navUpdate
        );

        void onRouteCalculated(
                int generation,
                GpxCodec.GpxRoute route,
                boolean directRoute,
                boolean importedGpx,
                String errorMessage,
                boolean tooLarge
        );

        void onRerouteCompleted(int generation, GpxCodec.GpxRoute newRoute, String errorMessage);

        void onNavigationArrived(NavigationEngine.NavUpdate update);

        void onTrackSaveCompleted(boolean success, String detail);

        /**
         * Something the location banner shows changed without a new fix: a provider was switched
         * on or off, or the satellite count changed.
         */
        void onLocationStatusChanged();
    }

    private static NavigationSession instance;

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService routingExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService gpxIoExecutor = Executors.newSingleThreadExecutor();
    private final NavigationEngine engine = new NavigationEngine();

    private VoiceSpeaker voiceSpeaker;
    private UiListener uiListener;
    private boolean uiActive;
    private boolean locationRegistered;
    private LocationListener locationListener;
    private Object satelliteToken;
    private int satellitesUsed = LocationStatus.SATELLITES_UNKNOWN;
    private int satellitesVisible = LocationStatus.SATELLITES_UNKNOWN;

    // Route & selection state preserved across configuration changes.
    private boolean hasSelection;
    private double selLat;
    private double selLon;
    private String selName = "";
    private String selBookmarkId;

    private GpxCodec.GpxRoute previewRoute;
    private boolean previewDirectRoute;
    private boolean previewImportedGpx;
    private boolean routeCalculating;
    /** Written under the lock; read without it by the routing thread to drop stale work. */
    private volatile int routeGeneration;
    private int routeVersion;
    private boolean rerouteInProgress;
    private int rerouteTicket;

    private boolean followLocation = true;
    private boolean headingUp;
    private String vehicleMode;

    private boolean hasLastKnownLoc;
    private double lastKnownLat;
    private double lastKnownLon;
    private float lastKnownAcc;
    private long lastLocElapsedMs;
    private String lastLocProvider = "";
    /** Monotonic time a GPS fix last arrived (taken or not); 0 if none since listening began. */
    private long lastGpsFixArrivalMs;

    // Hand-set position ("I am here"): held as the current fix with provider FixSelector.MANUAL.
    private String manualLabel = "";
    /** A device fix replaced the hand-set position; the UI tells the user once. */
    private boolean manualReplacedPending;
    // The device fix held before the hand-set one, restored by "Use GPS".
    private boolean hasFixBeforeManual;
    private double latBeforeManual;
    private double lonBeforeManual;
    private float accBeforeManual;
    private long msBeforeManual;
    private String providerBeforeManual = "";
    private boolean hasLastGpsBearing;
    private float lastGpsBearingDeg;
    private long lastGpsBearingElapsedMs;
    private boolean approxWarnedThisSession;
    private NavigationEngine.NavUpdate latestNavUpdate;
    private NavigationEngine.NavUpdate pendingArrivedUpdate;

    // Manual anchor (set from center crosshair when GPS is unreliable or absent).
    private boolean hasManualAnchor;
    private double anchorLat;
    private double anchorLon;
    private String anchorLabel = "";

    // Standalone GPX track logger (active without turn-by-turn navigation).
    private boolean standaloneRecording;
    private final List<double[]> standaloneRecordedTrack = new ArrayList<double[]>();
    private double standaloneRecordedDistanceMeters;
    private long standaloneStartElapsedMs;
    private Future<?> pendingGpxSaveFuture;

    private NavigationSession(Context context) {
        this.appContext = context.getApplicationContext();
        this.vehicleMode = AppPrefs.getTravelMode(appContext);
        this.engine.setTextProvider(new ContextTextProvider(appContext));
    }

    public static synchronized NavigationSession getInstance(Context context) {
        if (instance == null) {
            instance = new NavigationSession(context);
        }
        return instance;
    }

    /** Remakes the voice, so that it matches the words, and rewrites the notification. */
    public static synchronized void onLanguageChanged() {
        if (instance != null) {
            instance.applyLanguageChange();
        }
    }

    private synchronized void applyLanguageChange() {
        if (voiceSpeaker != null) {
            voiceSpeaker.shutdown();
            voiceSpeaker = null;
            ensureVoiceSpeakerLocked();
        }
        if (engine.isActive()) {
            if (latestNavUpdate != null) {
                updateServiceNotificationLocked(latestNavUpdate);
            } else {
                NavigationForegroundService.updateTextIfRunning(appContext,
                        appContext.getString(R.string.nav_notif_text));
            }
        } else if (standaloneRecording) {
            if (standaloneRecordedTrack.isEmpty()) {
                NavigationForegroundService.updateTextIfRunning(appContext,
                        appContext.getString(R.string.gpx_rec_notif_text));
            } else {
                updateStandaloneNotificationLocked();
            }
        }
    }

    public NavigationEngine getEngine() {
        return engine;
    }

    public synchronized void attachUi(UiListener listener) {
        this.uiListener = listener;
        this.uiActive = true;
        refreshLocationTracking();
    }

    public synchronized void detachUi(UiListener listener) {
        if (this.uiListener == listener) {
            this.uiListener = null;
        }
        this.uiActive = false;
        refreshLocationTracking();
    }

    public synchronized void refreshLocationTracking() {
        boolean shouldListen = (uiActive || engine.isActive() || standaloneRecording)
                && hasAnyLocationPermission(appContext);
        if (shouldListen && !locationRegistered) {
            registerLocationUpdates();
        } else if (!shouldListen && locationRegistered) {
            unregisterLocationUpdates();
        }
    }

    private void registerLocationUpdates() {
        try {
            LocationManager lm = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                return;
            }
            if (locationListener == null) {
                locationListener = new SessionLocationListener();
            }
            List<String> deviceProviders = null;
            try {
                deviceProviders = lm.getAllProviders();
            } catch (Exception ignored) {
            }
            boolean registeredAny = false;
            for (String provider : LocationFilter.providersToRequest(deviceProviders)) {
                try {
                    long interval = LocationFilter.intervalMs(provider);
                    float minDistance = LocationFilter.MIN_DISTANCE_M;
                    Looper looper = Looper.getMainLooper();
                    if (ApiCompat.isAtLeast(31)) {
                        if (!Api31LocationRequest.requestHighAccuracy(lm, provider, interval, minDistance,
                                locationListener, looper)) {
                            continue;
                        }
                    } else if (!Api19LocationRequest.requestHighAccuracy(lm, provider, interval,
                            minDistance, locationListener, looper)) {
                        lm.requestLocationUpdates(provider, interval, minDistance, locationListener, looper);
                    }
                    registeredAny = true;
                } catch (SecurityException ignored) {
                    // Coarse-only permission (GPS), or a provider this app may not use.
                } catch (IllegalArgumentException ignored) {
                    // The device has no such provider.
                }
            }
            locationRegistered = registeredAny;
            if (registeredAny) {
                lastGpsFixArrivalMs = 0L;
                registerSatelliteStatus(lm);
            }
        } catch (Throwable ignored) {
        }
    }

    private void registerSatelliteStatus(LocationManager lm) {
        if (satelliteToken != null) {
            return;
        }
        boolean fineGranted = !ApiCompat.isAtLeast(23) || Api23Permission.hasFineLocationPermission(appContext);
        if (!fineGranted) {
            return;
        }
        satelliteToken = SatelliteStatus.register(lm, new SatelliteStatus.Listener() {
            @Override
            public void onSatellites(int used, int visible) {
                setSatelliteCounts(used, visible);
            }

            @Override
            public void onSatellitesUnknown() {
                setSatelliteCounts(LocationStatus.SATELLITES_UNKNOWN, LocationStatus.SATELLITES_UNKNOWN);
            }
        }, mainHandler);
    }

    private void setSatelliteCounts(int used, int visible) {
        UiListener listener;
        synchronized (this) {
            if (used == satellitesUsed && visible == satellitesVisible) {
                return;
            }
            satellitesUsed = used;
            satellitesVisible = visible;
            listener = uiListener;
        }
        if (listener != null) {
            listener.onLocationStatusChanged();
        }
    }

    private void unregisterLocationUpdates() {
        if (!locationRegistered || locationListener == null) {
            return;
        }
        try {
            LocationManager lm = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) {
                lm.removeUpdates(locationListener);
                SatelliteStatus.unregister(lm, satelliteToken);
            }
        } catch (SecurityException ignored) {
        }
        satelliteToken = null;
        satellitesUsed = LocationStatus.SATELLITES_UNKNOWN;
        satellitesVisible = LocationStatus.SATELLITES_UNKNOWN;
        locationRegistered = false;
    }

    public static boolean hasAnyLocationPermission(Context context) {
        return !ApiCompat.isAtLeast(23) || Api23Permission.hasAnyLocationPermission(context);
    }

    public static boolean isGpsEnabled(Context context) {
        try {
            LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            return lm != null && lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isAnyLocationProviderEnabled(Context context) {
        try {
            LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                return false;
            }
            boolean gps = false;
            boolean net = false;
            try {
                gps = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
            } catch (Exception ignored) {
            }
            try {
                net = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
            } catch (Exception ignored) {
            }
            return gps || net;
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * What the location settings allow, as {@link LocationFreshness#sources}. Airplane mode counts
     * as "no network location": the 2026-11-16 report had GPS off and airplane mode on, and the
     * network provider stayed enabled while delivering nothing.
     */
    public static int locationSources(Context context) {
        boolean gps = true;
        boolean net = true;
        try {
            LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) {
                try {
                    gps = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
                } catch (Exception ignored) {
                    gps = false;
                }
                try {
                    net = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
                } catch (Exception ignored) {
                    net = false;
                }
            }
        } catch (Throwable ignored) {
        }
        boolean airplane = false;
        try {
            airplane = Settings.Global.getInt(context.getContentResolver(),
                    Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
        } catch (Throwable ignored) {
        }
        return LocationFreshness.sources(gps, net, airplane);
    }

    /**
     * Takes the newest usable fix the system remembers from any provider, by the same rules as
     * live fixes (its age aside: an old one is shown greyed out). Fixes are replayed oldest
     * first, so the result does not depend on the order the providers are listed in.
     *
     * @return the fix taken, or null if none was newer and good enough
     */
    public synchronized Location seedBestLastKnownLocation() {
        if (!hasAnyLocationPermission(appContext)) {
            return null;
        }
        try {
            LocationManager lm = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                return null;
            }
            List<String> deviceProviders = null;
            try {
                deviceProviders = lm.getAllProviders();
            } catch (Exception ignored) {
            }
            List<Location> remembered = new ArrayList<Location>();
            for (String provider : LocationFilter.providersToRequest(deviceProviders)) {
                try {
                    Location loc = lm.getLastKnownLocation(provider);
                    if (loc != null && BookmarkItem.isValidCoordinate(loc.getLatitude(), loc.getLongitude())) {
                        remembered.add(loc);
                    }
                } catch (SecurityException ignored) {
                } catch (IllegalArgumentException ignored) {
                }
            }
            Collections.sort(remembered, new Comparator<Location>() {
                @Override
                public int compare(Location a, Location b) {
                    long ta = a.getElapsedRealtimeNanos();
                    long tb = b.getElapsedRealtimeNanos();
                    return ta < tb ? -1 : (ta == tb ? 0 : 1);
                }
            });
            long nowMs = SystemClock.elapsedRealtime();
            Location taken = null;
            for (Location loc : remembered) {
                String provider = loc.getProvider() != null ? loc.getProvider() : "";
                float acc = FixSelector.accuracyOrDefault(loc.hasAccuracy(), loc.getAccuracy());
                long fixMs = loc.getElapsedRealtimeNanos() / 1000000L;
                if (!acceptAgainstHeldLocked(provider, loc.getLatitude(), loc.getLongitude(), acc, fixMs,
                        nowMs, true)) {
                    continue;
                }
                holdFixLocked(loc.getLatitude(), loc.getLongitude(), acc, fixMs, provider);
                taken = loc;
            }
            return taken;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Whether to take a fix against the one held. A hand-set position has its own rule (a fix must
     * agree with it), see {@link FixSelector#shouldAcceptAfterManual}.
     *
     * @param remembered the fix comes from getLastKnownLocation, so its age does not matter
     */
    private boolean acceptAgainstHeldLocked(String provider, double lat, double lon, float acc,
            long fixMs, long nowMs, boolean remembered) {
        if (!BookmarkItem.isValidCoordinate(lat, lon)) {
            return false;
        }
        float maxSpeed = FixSelector.maxSpeedMps(vehicleMode);
        if (hasLastKnownLoc && FixSelector.MANUAL.equals(lastLocProvider)) {
            double d = GeoMath.haversineMeters(lastKnownLat, lastKnownLon, lat, lon);
            return FixSelector.shouldAcceptAfterManual(lastKnownAcc, lastLocElapsedMs, acc, fixMs, nowMs, d,
                    maxSpeed, remembered ? Long.MAX_VALUE : FixSelector.MAX_AGE_ON_ARRIVAL_MS);
        }
        if (remembered) {
            return FixSelector.shouldAcceptRemembered(hasLastKnownLoc, lastLocProvider, lastKnownAcc,
                    lastLocElapsedMs, provider, acc, fixMs, nowMs, maxSpeed);
        }
        return FixSelector.shouldAccept(hasLastKnownLoc, lastLocProvider, lastKnownAcc, lastLocElapsedMs,
                provider, acc, fixMs, nowMs, maxSpeed);
    }

    /** Makes a fix the held one. Notes when a device fix replaces a hand-set position. */
    private void holdFixLocked(double lat, double lon, float acc, long fixMs, String provider) {
        boolean wasManual = hasLastKnownLoc && FixSelector.MANUAL.equals(lastLocProvider);
        boolean isManual = FixSelector.MANUAL.equals(provider);
        if (wasManual && !isManual) {
            manualReplacedPending = true;
            manualLabel = "";
        }
        hasLastKnownLoc = true;
        lastKnownLat = lat;
        lastKnownLon = lon;
        lastKnownAcc = acc;
        lastLocElapsedMs = fixMs;
        lastLocProvider = provider != null ? provider : "";
    }

    private void handleLocationChanged(Location loc) {
        if (loc == null) {
            return;
        }
        long nowMs = SystemClock.elapsedRealtime();
        long elapsedMs = loc.getElapsedRealtimeNanos() / 1000000L;
        if (elapsedMs <= 0L) {
            elapsedMs = nowMs;
        }
        boolean triggerApproxWarning = false;
        double lat = loc.getLatitude();
        double lon = loc.getLongitude();
        float acc = FixSelector.accuracyOrDefault(loc.hasAccuracy(), loc.getAccuracy());
        boolean hasBearing = loc.hasBearing();
        float bearingDeg = hasBearing ? loc.getBearing() : 0f;
        boolean hasSpeed = loc.hasSpeed();
        float speedMps = hasSpeed ? loc.getSpeed() : 0f;
        String provider = loc.getProvider() != null ? loc.getProvider() : "";

        synchronized (this) {
            if (LocationManager.GPS_PROVIDER.equals(provider)) {
                // GPS works, even if this fix is not taken: it is not "searching".
                lastGpsFixArrivalMs = nowMs;
            }
            if (!acceptAgainstHeldLocked(provider, lat, lon, acc, elapsedMs, nowMs, false)) {
                return;
            }
            holdFixLocked(lat, lon, acc, elapsedMs, provider);
            if (hasSpeed && speedMps >= 0.7f && hasBearing && acc <= 35f) {
                hasLastGpsBearing = true;
                lastGpsBearingDeg = bearingDeg;
                lastGpsBearingElapsedMs = elapsedMs;
            }

            boolean fineGranted = !ApiCompat.isAtLeast(23)
                    || Api23Permission.hasFineLocationPermission(appContext);
            if ((!fineGranted || acc >= 100f) && !approxWarnedThisSession) {
                approxWarnedThisSession = true;
                triggerApproxWarning = true;
            }
        }
        double ele = loc.hasAltitude() ? loc.getAltitude() : Double.NaN;
        long utcMs = loc.getTime() > 0L ? loc.getTime() : System.currentTimeMillis();
        deliverFix(lat, lon, acc, ele, elapsedMs, utcMs, hasBearing, bearingDeg, hasSpeed, speedMps,
                true, triggerApproxWarning);
    }

    /**
     * Hands a fix that was taken to navigation, the track recorder and the UI. Call without the
     * lock held.
     *
     * @param record whether the point may go into a recorded track (a hand-set one may not)
     */
    private void deliverFix(double lat, double lon, float acc, double ele, long elapsedMs, long utcMs,
            boolean hasBearing, float bearingDeg, boolean hasSpeed, float speedMps, boolean record,
            boolean triggerApproxWarning) {
        NavigationEngine.NavUpdate update = null;
        final int activeGen;
        boolean shouldTriggerReroute = false;
        synchronized (this) {
            activeGen = routeGeneration;
            if (engine.isActive()) {
                boolean voiceJa = voiceSpeaker != null && voiceSpeaker.isJapaneseVoiceUsed();
                update = engine.onLocation(lat, lon, acc, ele, elapsedMs, utcMs, voiceJa, record,
                        hasSpeed ? speedMps : Float.NaN);
                latestNavUpdate = update;

                if (update.speakNow && AppPrefs.isVoiceGuidanceEnabled(appContext)) {
                    ensureVoiceSpeakerLocked();
                    if (voiceSpeaker != null) {
                        voiceSpeaker.speak(update.spokenPrompt);
                    }
                }
                updateServiceNotificationLocked(update);
                if (!update.arrived && update.shouldReroute && !rerouteInProgress) {
                    rerouteInProgress = true;
                    shouldTriggerReroute = true;
                }
            } else if (standaloneRecording && record) {
                recordStandalonePointLocked(lat, lon, ele, acc, utcMs);
            }
        }

        if (update != null && update.arrived) {
            synchronized (this) {
                pendingArrivedUpdate = update;
                if (voiceSpeaker != null) {
                    // Stopping below would cut off the arrival message that was just started.
                    voiceSpeaker.shutdownWhenFinished();
                    voiceSpeaker = null;
                }
                stopNavigationLocked(AppPrefs.isRecordGpx(appContext));
            }
            UiListener listener = this.uiListener;
            if (listener != null) {
                NavigationEngine.NavUpdate consumed = consumePendingArrivedUpdate();
                if (consumed != null) {
                    listener.onNavigationArrived(consumed);
                }
            }
        } else if (shouldTriggerReroute) {
            triggerRerouteAsync(activeGen, lat, lon, selLat, selLon, getVehicleMode());
        }

        UiListener listener = this.uiListener;
        if (listener != null) {
            listener.onLocationUpdated(
                    lat,
                    lon,
                    acc,
                    hasBearing,
                    bearingDeg,
                    hasSpeed,
                    speedMps,
                    elapsedMs,
                    triggerApproxWarning,
                    update
            );
        }
    }

    /**
     * "I am here": holds a hand-set position as the current fix, as of now. It ages like any fix,
     * and a device fix that agrees with it (and is good enough) replaces it. During navigation it
     * moves the guidance on, but it never goes into a recorded track.
     *
     * @param accM  from {@link FixSelector#manualAccuracyM}
     * @param label name of a nearby landmark, or empty
     */
    public void setManualFix(double lat, double lon, float accM, String label) {
        if (!BookmarkItem.isValidCoordinate(lat, lon)) {
            return;
        }
        long nowMs = SystemClock.elapsedRealtime();
        synchronized (this) {
            if (!(hasLastKnownLoc && FixSelector.MANUAL.equals(lastLocProvider))) {
                hasFixBeforeManual = hasLastKnownLoc;
                latBeforeManual = lastKnownLat;
                lonBeforeManual = lastKnownLon;
                accBeforeManual = lastKnownAcc;
                msBeforeManual = lastLocElapsedMs;
                providerBeforeManual = lastLocProvider;
            }
            holdFixLocked(lat, lon, Math.max(accM, FixSelector.MANUAL_MIN_ACCURACY_M), nowMs, FixSelector.MANUAL);
            manualLabel = label != null ? label : "";
            manualReplacedPending = false;
        }
        deliverFix(lat, lon, Math.max(accM, FixSelector.MANUAL_MIN_ACCURACY_M), Double.NaN, nowMs,
                System.currentTimeMillis(), false, 0f, false, 0f, false, false);
    }

    /**
     * "Use GPS": drops the hand-set position and goes back to the device fix held before it (which
     * may be old, and is then shown as old). With none, no fix is held until the next one arrives.
     *
     * @return true if a fix is held afterwards
     */
    public synchronized boolean clearManualFix() {
        if (!(hasLastKnownLoc && FixSelector.MANUAL.equals(lastLocProvider))) {
            return hasLastKnownLoc;
        }
        manualLabel = "";
        manualReplacedPending = false;
        if (hasFixBeforeManual) {
            hasLastKnownLoc = true;
            lastKnownLat = latBeforeManual;
            lastKnownLon = lonBeforeManual;
            lastKnownAcc = accBeforeManual;
            lastLocElapsedMs = msBeforeManual;
            lastLocProvider = providerBeforeManual;
        } else {
            hasLastKnownLoc = false;
            lastLocElapsedMs = 0L;
            lastLocProvider = "";
        }
        hasFixBeforeManual = false;
        return hasLastKnownLoc;
    }

    public synchronized boolean isManualFix() {
        return hasLastKnownLoc && FixSelector.MANUAL.equals(lastLocProvider);
    }

    public synchronized String getManualLabel() {
        return manualLabel;
    }

    /** Names the hand-set position once a nearby landmark is found, if it is still the one held. */
    public synchronized void setManualLabelIfAt(double lat, double lon, String label) {
        if (isManualFix() && lastKnownLat == lat && lastKnownLon == lon && label != null) {
            manualLabel = label;
        }
    }

    /** @return true once after a device fix replaced the hand-set position */
    public synchronized boolean consumeManualReplaced() {
        boolean was = manualReplacedPending;
        manualReplacedPending = false;
        return was;
    }

    private void recordStandalonePointLocked(double lat, double lon, double ele, float acc, long utcMs) {
        boolean first = standaloneRecordedTrack.isEmpty();
        double step = Double.NaN;
        if (!first) {
            double[] last = standaloneRecordedTrack.get(standaloneRecordedTrack.size() - 1);
            step = GeoMath.haversineMeters(last[0], last[1], lat, lon);
        }
        if (!TrackRecordPolicy.shouldRecord(first, acc, step)) {
            return;
        }
        if (!first) {
            standaloneRecordedDistanceMeters += step;
        }
        standaloneRecordedTrack.add(new double[] { lat, lon, ele, (double) utcMs });
        updateStandaloneNotificationLocked();
    }

    private void updateStandaloneNotificationLocked() {
        String distStr = GeoMath.formatDistance(standaloneRecordedDistanceMeters, isAppJapanese());
        String notifText = appContext.getString(R.string.gpx_rec_notif_progress, distStr, standaloneRecordedTrack.size());
        NavigationForegroundService.updateTextIfRunning(appContext, notifText);
    }

    private void updateServiceNotificationLocked(NavigationEngine.NavUpdate update) {
        if (update == null || !engine.isActive()) {
            return;
        }
        String notifText;
        if (update.offRoute) {
            String distStr = GeoMath.formatDistance(update.offRouteMeters, isAppJapanese());
            notifText = appContext.getString(R.string.nav_off_route, distStr);
        } else if (update.nextCue != null) {
            String action = engineManText(update.nextCue.getManeuver());
            String distStr = GeoMath.formatDistance(update.distanceToNextCueMeters, isAppJapanese());
            notifText = appContext.getString(R.string.nav_turn_in, distStr, action);
            if (update.followingCue != null) {
                String following = NavigationEngine.followingActionText(
                        engineManText(update.followingCue.getManeuver()), isAppJapanese());
                notifText = notifText + " · " + appContext.getString(R.string.nav_following, following);
            }
        } else {
            notifText = appContext.getString(R.string.nav_notif_text);
        }
        NavigationForegroundService.updateTextIfRunning(appContext, notifText);
    }

    private String engineManText(TurnCue.Maneuver maneuver) {
        boolean ja = isAppJapanese();
        return NavigationEngine.localizeManeuver(maneuver, ja);
    }

    private boolean isAppJapanese() {
        return "ja".equals(Locale.getDefault().getLanguage());
    }

    private void ensureVoiceSpeakerLocked() {
        if (voiceSpeaker == null) {
            voiceSpeaker = new VoiceSpeaker(appContext);
        }
    }

    public synchronized void startRouteCalculationAsync(
            final double startLat,
            final double startLon,
            final double destLat,
            final double destLon,
            final String mode,
            final boolean fast
    ) {
        final int gen = ++routeGeneration;
        routeCalculating = true;
        previewRoute = null;
        previewDirectRoute = false;
        previewImportedGpx = false;

        routingExecutor.execute(new Runnable() {
            @Override
            public void run() {
                Cancellation stale = staleRouteCheck(gen);
                if (stale.isCancelled()) {
                    return;
                }
                boolean brouterInstalled = BRouterClient.isBRouterInstalled(appContext);
                BRouterClient.RouteResult result = null;
                String parseError = null;
                if (brouterInstalled) {
                    result = BRouterClient.calculateRouteBlocking(
                            appContext, startLat, startLon, destLat, destLon, mode, fast);
                    if (result.brouterAvailable && result.gpxXml != null) {
                        try {
                            GpxCodec.GpxRoute parsed = GpxCodec.parseGpx(result.gpxXml);
                            if (!parsed.getTrackPoints().isEmpty()) {
                                onRouteCalcSuccess(gen, parsed, false, false, null, false);
                                return;
                            }
                        } catch (IllegalArgumentException e) {
                            parseError = e.getMessage();
                        }
                    }
                }

                if (stale.isCancelled()) {
                    return;
                }
                MapFileRouter.Result builtin = MapFileRouter.calculateRoute(
                        appContext, startLat, startLon, destLat, destLon, mode, fast, stale);
                if (builtin.cancelled) {
                    return;
                }
                if (builtin.hasRoute()) {
                    onRouteCalcSuccess(gen, builtin.route, false, false, null, false);
                    return;
                }

                boolean tooLarge = result != null && result.tooLarge;
                String err;
                if (tooLarge) {
                    err = appContext.getString(R.string.route_too_large_error);
                } else if (parseError != null && !parseError.isEmpty()) {
                    err = appContext.getString(R.string.route_error_detail, parseError);
                } else if (!brouterInstalled || (result != null && !result.brouterAvailable)) {
                    // The built-in router (no extra app needed) is what failed here: say so,
                    // rather than blame BRouter, which is optional.
                    err = builtinFailureText(
                            startLat, startLon, destLat, destLon, builtin.memoryLimited);
                } else if (result != null && result.error != null && !result.error.isEmpty()) {
                    err = appContext.getString(R.string.route_error_detail, result.error);
                } else {
                    err = appContext.getString(R.string.route_failed_fallback);
                }
                onRouteCalcSuccess(gen, null, true, false, err, tooLarge);
            }
        });
    }

    /** Why the built-in router gave no route, in words for the user. */
    private String builtinFailureText(double startLat, double startLon,
            double destLat, double destLon, boolean memoryLimited) {
        if (MapFileRouter.isTooFar(startLat, startLon, destLat, destLon)) {
            return appContext.getString(R.string.route_builtin_too_far,
                    GeoMath.formatDistance(MapFileRouter.MAX_ROUTE_AIR_METERS, isAppJapanese()));
        }
        return appContext.getString(memoryLimited
                ? R.string.route_builtin_memory : R.string.route_builtin_failed);
    }

    private Cancellation staleRouteCheck(final int gen) {
        return new Cancellation() {
            @Override
            public boolean isCancelled() {
                return gen != routeGeneration;
            }
        };
    }

    private void onRouteCalcSuccess(
            final int gen,
            final GpxCodec.GpxRoute route,
            final boolean directRoute,
            final boolean importedGpx,
            final String errorMessage,
            final boolean tooLarge
    ) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                UiListener listener;
                synchronized (NavigationSession.this) {
                    if (gen != routeGeneration) {
                        return;
                    }
                    routeCalculating = false;
                    previewRoute = route;
                    previewDirectRoute = directRoute;
                    previewImportedGpx = importedGpx;
                    routeVersion++;
                    listener = uiListener;
                }
                if (listener != null) {
                    listener.onRouteCalculated(gen, route, directRoute, importedGpx, errorMessage, tooLarge);
                }
            }
        });
    }

    private void triggerRerouteAsync(
            final int expectedGen,
            final double lat,
            final double lon,
            final double destLat,
            final double destLon,
            final String mode
    ) {
        final boolean fast = AppPrefs.isFastRoute(appContext);
        final int ticket;
        synchronized (this) {
            ticket = ++rerouteTicket;
        }
        routingExecutor.execute(new Runnable() {
            @Override
            public void run() {
                Cancellation stale = staleRouteCheck(expectedGen);
                if (stale.isCancelled()) {
                    finishReroute(null, null);
                    return;
                }
                boolean brouterInstalled = BRouterClient.isBRouterInstalled(appContext);
                BRouterClient.RouteResult result = null;
                GpxCodec.GpxRoute parsedTmp = null;
                String errTmp = null;
                if (brouterInstalled) {
                    result = BRouterClient.calculateRouteBlocking(
                            appContext, lat, lon, destLat, destLon, mode, fast);
                    if (result.brouterAvailable && result.gpxXml != null) {
                        try {
                            GpxCodec.GpxRoute candidate = GpxCodec.parseGpx(result.gpxXml);
                            if (!candidate.getTrackPoints().isEmpty()) {
                                parsedTmp = candidate;
                            }
                        } catch (IllegalArgumentException e) {
                            errTmp = e.getMessage();
                        }
                    }
                }
                boolean builtinMemoryLimited = false;
                if (parsedTmp == null) {
                    MapFileRouter.Result builtin = MapFileRouter.calculateRoute(
                            appContext, lat, lon, destLat, destLon, mode, fast, stale);
                    if (builtin.cancelled) {
                        finishReroute(null, null);
                        return;
                    }
                    if (builtin.hasRoute()) {
                        parsedTmp = builtin.route;
                    }
                    builtinMemoryLimited = builtin.memoryLimited;
                }
                if (parsedTmp == null && errTmp == null) {
                    if (result != null && result.tooLarge) {
                        errTmp = appContext.getString(R.string.route_too_large_error);
                    } else if (result != null && result.error != null && !result.error.isEmpty()) {
                        errTmp = result.error;
                    } else if (!brouterInstalled || (result != null && !result.brouterAvailable)) {
                        errTmp = builtinFailureText(
                                lat, lon, destLat, destLon, builtinMemoryLimited);
                    }
                }
                finishReroute(parsedTmp,
                        errTmp != null ? errTmp : appContext.getString(R.string.route_failed_fallback));
            }

            private void finishReroute(final GpxCodec.GpxRoute parsed, final String err) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        UiListener listener;
                        synchronized (NavigationSession.this) {
                            // A newer reroute owns the flag (navigation was restarted).
                            if (ticket == rerouteTicket) {
                                rerouteInProgress = false;
                            }
                            if (!engine.isActive() || expectedGen != routeGeneration) {
                                return;
                            }
                            if (parsed != null) {
                                previewRoute = parsed;
                                previewDirectRoute = false;
                                previewImportedGpx = false;
                                routeVersion++;
                                engine.updateRouteAfterReroute(parsed, SystemClock.elapsedRealtime());
                            }
                            listener = uiListener;
                        }
                        if (listener != null) {
                            listener.onRerouteCompleted(expectedGen, parsed, parsed == null ? err : null);
                        }
                    }
                });
            }
        });
    }

    public synchronized void startNavigation() {
        if (!hasSelection) {
            return;
        }
        if (standaloneRecording) {
            stopStandaloneRecordingLocked(true);
        }
        pendingArrivedUpdate = null;
        latestNavUpdate = null;
        rerouteInProgress = false;
        // A course from an earlier walk must not steer this one. Starting while already moving
        // keeps a fresh course, so the first seconds of navigation already face the right way.
        long nowElapsed = SystemClock.elapsedRealtime();
        if (lastGpsBearingElapsedMs <= 0L
                || (nowElapsed - lastGpsBearingElapsedMs) >= GPS_BEARING_HOLD_MS) {
            hasLastGpsBearing = false;
        }
        if (previewRoute != null && !previewRoute.getTrackPoints().isEmpty()) {
            engine.startRoute(previewRoute, selLat, selLon);
            engine.setRerouteEnabled(!previewImportedGpx);
        } else {
            engine.startRoute(null, selLat, selLon);
            engine.setRerouteEnabled(false);
        }
        if (AppPrefs.isVoiceGuidanceEnabled(appContext)) {
            ensureVoiceSpeakerLocked();
        }
        followLocation = true;
        NavigationForegroundService.start(appContext, selName);
        refreshLocationTracking();
    }

    /**
     * Switches spoken guidance on or off (the same setting as in Settings). Off also silences what
     * is being said now; on during navigation gets the speaker ready for the next prompt.
     */
    public synchronized void setVoiceGuidanceEnabled(boolean enabled) {
        AppPrefs.setVoiceGuidanceEnabled(appContext, enabled);
        if (!enabled) {
            if (voiceSpeaker != null) {
                voiceSpeaker.stop();
            }
        } else if (engine.isActive()) {
            ensureVoiceSpeakerLocked();
        }
    }

    public synchronized void stopNavigation(Context context, boolean saveRecordedTrack) {
        stopNavigationLocked(saveRecordedTrack);
    }

    private Future<?> stopNavigationLocked(boolean saveRecordedTrack) {
        if (!engine.isActive()) {
            return null;
        }
        List<double[]> snapshot = engine.getRecordedTrackSnapshot();
        String trackTitle = (selName != null && !selName.isEmpty()) ? selName : "track";

        engine.stop();
        latestNavUpdate = null;
        rerouteInProgress = false;
        headingUp = false;
        if (voiceSpeaker != null) {
            voiceSpeaker.shutdown();
            voiceSpeaker = null;
        }
        if (!standaloneRecording) {
            NavigationForegroundService.stop(appContext);
        }
        refreshLocationTracking();

        if (saveRecordedTrack && AppPrefs.isRecordGpx(appContext) && snapshot.size() >= 2) {
            Future<?> future = saveRecordedTrackAsync(trackTitle, snapshot);
            pendingGpxSaveFuture = future;
            return future;
        }
        return null;
    }

    public void stopIfActiveAndSaveOnServiceExit() {
        Future<?> navFuture = null;
        Future<?> standaloneFuture = null;
        synchronized (this) {
            if (engine.isActive()) {
                navFuture = stopNavigationLocked(AppPrefs.isRecordGpx(appContext));
            }
            if (standaloneRecording) {
                standaloneFuture = stopStandaloneRecordingLocked(true);
            }
            if (navFuture == null && standaloneFuture == null) {
                navFuture = pendingGpxSaveFuture;
            }
        }
        awaitFutureQuietly(navFuture, 3000L);
        awaitFutureQuietly(standaloneFuture, 3000L);
    }

    private static void awaitFutureQuietly(Future<?> future, long timeoutMs) {
        if (future == null || future.isDone()) {
            return;
        }
        try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
        }
    }

    public synchronized boolean startStandaloneRecording() {
        if (engine.isActive() || standaloneRecording || !hasAnyLocationPermission(appContext)) {
            return false;
        }
        standaloneRecordedTrack.clear();
        standaloneRecordedDistanceMeters = 0.0;
        standaloneStartElapsedMs = SystemClock.elapsedRealtime();
        standaloneRecording = true;
        if (hasLastKnownLoc && !FixSelector.MANUAL.equals(lastLocProvider)
                && lastLocElapsedMs > 0L && lastKnownAcc <= 60f
                && (standaloneStartElapsedMs - lastLocElapsedMs) <= 20000L) {
            standaloneRecordedTrack.add(new double[] {
                    lastKnownLat, lastKnownLon, Double.NaN, (double) System.currentTimeMillis()
            });
        }
        NavigationForegroundService.start(appContext, appContext.getString(R.string.gpx_rec_notif_text));
        refreshLocationTracking();
        return true;
    }

    public synchronized int stopStandaloneRecordingAndSave() {
        if (!standaloneRecording) {
            return 0;
        }
        int count = standaloneRecordedTrack.size();
        stopStandaloneRecordingLocked(true);
        return count;
    }

    private Future<?> stopStandaloneRecordingLocked(boolean save) {
        if (!standaloneRecording) {
            return null;
        }
        standaloneRecording = false;
        List<double[]> snapshot = new ArrayList<double[]>(standaloneRecordedTrack);
        standaloneRecordedTrack.clear();
        standaloneRecordedDistanceMeters = 0.0;
        standaloneStartElapsedMs = 0L;
        if (!engine.isActive()) {
            NavigationForegroundService.stop(appContext);
        }
        refreshLocationTracking();
        if (save && snapshot.size() >= 2) {
            Future<?> future = saveRecordedTrackAsync("walk_log", snapshot);
            pendingGpxSaveFuture = future;
            return future;
        }
        return null;
    }

    private Future<?> saveRecordedTrackAsync(final String trackTitle, final List<double[]> snapshot) {
        return gpxIoExecutor.submit(new Runnable() {
            @Override
            public void run() {
                File dir = StorageLocator.getSubDir(appContext, StorageLocator.DIR_GPX);
                SimpleDateFormat df = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
                String stamp = df.format(new Date());
                File outFile = new File(dir, "track_" + stamp + ".gpx");
                File tmpFile = new File(dir, ".track_" + stamp + ".gpx.tmp");
                FileOutputStream fos = null;
                BufferedWriter bw = null;
                try {
                    fos = new FileOutputStream(tmpFile, false);
                    bw = new BufferedWriter(new OutputStreamWriter(fos, "UTF-8"));
                    GpxCodec.writeGpx(trackTitle, snapshot, bw);
                    bw.flush();
                    fos.getFD().sync();
                    bw.close();
                    bw = null;
                    fos = null;
                    if (!tmpFile.renameTo(outFile)) {
                        throw new IOException("Failed to rename GPX track");
                    }
                    notifyTrackSaved(true, outFile.getName());
                } catch (Exception e) {
                    String err = e.getMessage() != null ? e.getMessage() : "I/O error";
                    notifyTrackSaved(false, err);
                } finally {
                    if (bw != null) {
                        try {
                            bw.close();
                        } catch (IOException ignored) {
                        }
                    } else if (fos != null) {
                        try {
                            fos.close();
                        } catch (IOException ignored) {
                        }
                    }
                    if (tmpFile.exists()) {
                        tmpFile.delete();
                    }
                }
            }
        });
    }

    private void notifyTrackSaved(final boolean success, final String detail) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                UiListener listener = uiListener;
                if (listener != null) {
                    listener.onTrackSaveCompleted(success, detail);
                } else {
                    String msg = success
                            ? appContext.getString(R.string.track_saved_toast, detail)
                            : appContext.getString(R.string.track_save_failed, detail);
                    Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    // State getters/setters for Activity restore and UI updates
    public synchronized boolean isNavActive() {
        return engine.isActive();
    }

    public synchronized boolean isRouteCalculating() {
        return routeCalculating;
    }

    public synchronized int nextRouteGeneration() {
        routeCalculating = false;
        return ++routeGeneration;
    }

    public synchronized void setSelection(double lat, double lon, String name, String bookmarkId) {
        this.hasSelection = true;
        this.selLat = lat;
        this.selLon = lon;
        this.selName = name != null ? name : "";
        this.selBookmarkId = (bookmarkId != null && !bookmarkId.isEmpty()) ? bookmarkId : null;
    }

    public synchronized void setPreviewRoute(GpxCodec.GpxRoute route, boolean directRoute, boolean importedGpx) {
        this.previewRoute = route;
        this.previewDirectRoute = directRoute;
        this.previewImportedGpx = importedGpx;
        this.routeCalculating = false;
        this.routeVersion++;
    }

    public synchronized boolean reversePreviewRoute() {
        if (engine.isActive() || previewRoute == null || previewRoute.getTrackPoints().size() < 2) {
            return false;
        }
        GpxCodec.GpxRoute reversed = GpxCodec.reverseRoute(previewRoute);
        if (reversed == null || reversed.getTrackPoints().isEmpty()) {
            return false;
        }
        this.previewRoute = reversed;
        this.previewDirectRoute = false;
        this.previewImportedGpx = true;
        this.routeVersion++;
        List<double[]> pts = reversed.getTrackPoints();
        double[] dest = pts.get(pts.size() - 1);
        this.hasSelection = true;
        this.selLat = dest[0];
        this.selLon = dest[1];
        this.selBookmarkId = null;
        return true;
    }

    public synchronized void clearSelectionAndRoute() {
        this.hasSelection = false;
        this.selLat = 0.0;
        this.selLon = 0.0;
        this.selName = "";
        this.selBookmarkId = null;
        this.previewRoute = null;
        this.previewDirectRoute = false;
        this.previewImportedGpx = false;
        this.routeCalculating = false;
        this.rerouteInProgress = false;
        this.routeGeneration++;
        this.routeVersion++;
    }

    public synchronized boolean hasSelection() {
        return hasSelection;
    }

    public synchronized double getSelLat() {
        return selLat;
    }

    public synchronized double getSelLon() {
        return selLon;
    }

    public synchronized String getSelName() {
        return selName;
    }

    public synchronized String getSelBookmarkId() {
        return selBookmarkId;
    }

    public synchronized void setSelBookmarkId(String bookmarkId) {
        this.selBookmarkId = (bookmarkId != null && !bookmarkId.isEmpty()) ? bookmarkId : null;
    }

    public synchronized GpxCodec.GpxRoute getPreviewRoute() {
        return previewRoute;
    }

    public synchronized int getRouteVersion() {
        return routeVersion;
    }

    public synchronized boolean isRerouteInProgress() {
        return rerouteInProgress;
    }

    public synchronized boolean isPreviewDirectRoute() {
        return previewDirectRoute;
    }

    public synchronized boolean isPreviewImportedGpx() {
        return previewImportedGpx;
    }

    public synchronized boolean isFollowLocation() {
        return followLocation;
    }

    public synchronized void setFollowLocation(boolean followLocation) {
        this.followLocation = followLocation;
    }

    public synchronized boolean isHeadingUp() {
        return headingUp;
    }

    public synchronized void setHeadingUp(boolean headingUp) {
        this.headingUp = headingUp;
    }

    public synchronized String getVehicleMode() {
        return vehicleMode;
    }

    public synchronized void setVehicleMode(String vehicleMode) {
        this.vehicleMode = "bicycle".equals(vehicleMode) ? "bicycle" : "foot";
        AppPrefs.setTravelMode(appContext, this.vehicleMode);
    }

    public synchronized boolean hasLastKnownLocation() {
        return hasLastKnownLoc;
    }

    public synchronized double getLastKnownLat() {
        return lastKnownLat;
    }

    public synchronized double getLastKnownLon() {
        return lastKnownLon;
    }

    /** Monotonic time (elapsedRealtime, ms) of the last fix; 0 or less when unknown. */
    public synchronized long getLastLocElapsedMs() {
        return lastLocElapsedMs;
    }

    public synchronized float getLastKnownAcc() {
        return lastKnownAcc;
    }

    public synchronized boolean hasLastGpsBearing() {
        return hasLastGpsBearing;
    }

    public synchronized float getLastGpsBearingDeg() {
        return lastGpsBearingDeg;
    }

    public synchronized long getLastGpsBearingElapsedMs() {
        return lastGpsBearingElapsedMs;
    }

    public synchronized NavigationEngine.NavUpdate getLatestNavUpdate() {
        return latestNavUpdate;
    }

    public synchronized NavigationEngine.NavUpdate consumePendingArrivedUpdate() {
        NavigationEngine.NavUpdate out = pendingArrivedUpdate;
        pendingArrivedUpdate = null;
        return out;
    }

    public synchronized boolean isStandaloneRecording() {
        return standaloneRecording;
    }

    public synchronized List<double[]> getStandaloneTrackSnapshot() {
        return new ArrayList<double[]>(standaloneRecordedTrack);
    }

    public synchronized int getStandalonePointCount() {
        return standaloneRecordedTrack.size();
    }

    public synchronized double getStandaloneDistanceMeters() {
        return standaloneRecordedDistanceMeters;
    }

    public synchronized long getStandaloneDurationMillis() {
        if (!standaloneRecording || standaloneStartElapsedMs <= 0L) {
            return 0L;
        }
        return Math.max(0L, SystemClock.elapsedRealtime() - standaloneStartElapsedMs);
    }

    public synchronized void setManualAnchor(double lat, double lon, String label) {
        this.hasManualAnchor = true;
        this.anchorLat = lat;
        this.anchorLon = lon;
        this.anchorLabel = label != null ? label : "";
    }

    public synchronized void clearManualAnchor() {
        this.hasManualAnchor = false;
        this.anchorLat = 0.0;
        this.anchorLon = 0.0;
        this.anchorLabel = "";
    }

    public synchronized boolean hasManualAnchor() {
        return hasManualAnchor;
    }

    public synchronized double getAnchorLat() {
        return anchorLat;
    }

    public synchronized double getAnchorLon() {
        return anchorLon;
    }

    public synchronized String getAnchorLabel() {
        return anchorLabel;
    }

    /** Monotonic time a GPS fix last arrived; 0 or less if none since listening began. */
    public synchronized long getLastGpsFixArrivalMs() {
        return lastGpsFixArrivalMs;
    }

    public synchronized boolean isLocationListening() {
        return locationRegistered;
    }

    /** Satellites used in the last fix, or {@link LocationStatus#SATELLITES_UNKNOWN}. */
    public synchronized int getSatellitesUsed() {
        return satellitesUsed;
    }

    /** Satellites with a signal, or {@link LocationStatus#SATELLITES_UNKNOWN}. */
    public synchronized int getSatellitesVisible() {
        return satellitesVisible;
    }

    private void notifyLocationStatusChanged() {
        UiListener listener;
        synchronized (this) {
            listener = uiListener;
        }
        if (listener != null) {
            listener.onLocationStatusChanged();
        }
    }

    public synchronized boolean hasEffectiveOrigin() {
        return hasManualAnchor || hasLastKnownLoc;
    }

    public synchronized double getEffectiveOriginLat() {
        return hasManualAnchor ? anchorLat : lastKnownLat;
    }

    public synchronized double getEffectiveOriginLon() {
        return hasManualAnchor ? anchorLon : lastKnownLon;
    }

    private final class SessionLocationListener implements LocationListener {
        @Override
        public void onLocationChanged(Location location) {
            handleLocationChanged(location);
        }

        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {
        }

        @Override
        public void onProviderEnabled(String provider) {
            notifyLocationStatusChanged();
        }

        @Override
        public void onProviderDisabled(String provider) {
            notifyLocationStatusChanged();
        }
    }

    private static final class ContextTextProvider implements NavigationEngine.TextProvider {
        private final Context ctx;

        ContextTextProvider(Context ctx) {
            this.ctx = ctx.getApplicationContext();
        }

        private boolean matchesAppLocale(boolean japanese) {
            boolean appJa = "ja".equals(Locale.getDefault().getLanguage());
            return japanese == appJa;
        }

        @Override
        public String formatDistance(double meters, boolean japanese) {
            return GeoMath.formatDistance(meters, japanese);
        }

        @Override
        public String maneuverText(TurnCue.Maneuver maneuver, boolean japanese) {
            if (!matchesAppLocale(japanese)) {
                return NavigationEngine.localizeManeuver(maneuver, japanese);
            }
            if (maneuver == null) {
                return ctx.getString(R.string.nav_maneuver_straight);
            }
            switch (maneuver) {
                case LEFT:
                    return ctx.getString(R.string.nav_maneuver_left);
                case SLIGHT_LEFT:
                    return ctx.getString(R.string.nav_maneuver_slight_left);
                case SHARP_LEFT:
                    return ctx.getString(R.string.nav_maneuver_sharp_left);
                case RIGHT:
                    return ctx.getString(R.string.nav_maneuver_right);
                case SLIGHT_RIGHT:
                    return ctx.getString(R.string.nav_maneuver_slight_right);
                case SHARP_RIGHT:
                    return ctx.getString(R.string.nav_maneuver_sharp_right);
                case UTURN:
                    return ctx.getString(R.string.nav_maneuver_uturn);
                case ROUNDABOUT:
                    return ctx.getString(R.string.nav_maneuver_roundabout);
                case ARRIVE:
                    return ctx.getString(R.string.nav_maneuver_arrive);
                case START:
                    return ctx.getString(R.string.nav_maneuver_start);
                case STRAIGHT:
                default:
                    return ctx.getString(R.string.nav_maneuver_straight);
            }
        }

        @Override
        public String promptNow(String actionText, boolean japanese) {
            if (matchesAppLocale(japanese)) {
                return ctx.getString(R.string.nav_prompt_now, actionText);
            }
            return japanese ? ("\u307e\u3082\u306a\u304f" + actionText) : (actionText + " now");
        }

        @Override
        public String promptIn(String distText, String actionText, boolean japanese) {
            if (matchesAppLocale(japanese)) {
                return ctx.getString(R.string.nav_prompt_in, distText, actionText);
            }
            return japanese ? (distText + "\u5148\u3001" + actionText) : ("In " + distText + ", " + actionText);
        }

        @Override
        public String arrivedText(boolean japanese) {
            if (matchesAppLocale(japanese)) {
                return ctx.getString(R.string.nav_arrived);
            }
            return japanese ? "\u76ee\u7684\u5730\u4ed8\u8fd1\u306b\u5230\u7740\u3057\u307e\u3057\u305f" : "Arrived at destination";
        }

        @Override
        public String promptThen(String prompt, String followingActionText, boolean japanese) {
            if (matchesAppLocale(japanese)) {
                return ctx.getString(R.string.nav_prompt_then, prompt, followingActionText);
            }
            return japanese ? (prompt + "\u3001\u305d\u306e\u5148\u3059\u3050" + followingActionText)
                    : (prompt + ", then " + followingActionText);
        }

        @Override
        public String continueFor(String distText, boolean japanese) {
            if (matchesAppLocale(japanese)) {
                return ctx.getString(R.string.nav_continue_for, distText);
            }
            return japanese ? ("\u3053\u306e\u5148 " + distText + "\u3001\u9053\u306a\u308a\u3067\u3059")
                    : ("Continue for " + distText);
        }
    }
}
