// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.routing;

import java.util.ArrayList;
import java.util.List;

import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.GpxCodec;
import io.github.drawerdev.pathpocket.core.TrackRecordPolicy;
import io.github.drawerdev.pathpocket.core.TurnCue;

public final class NavigationEngine {
    public static final double OFF_ROUTE_THRESHOLD_METERS = 50.0;
    public static final long OFF_ROUTE_DURATION_MS = 5000L;
    public static final long REROUTE_COOLDOWN_MS = 15000L;
    public static final double ARRIVAL_RADIUS_METERS = 25.0;

    /**
     * A fix this sharp or sharper may move the guidance on: advance along the route, end it on
     * arrival, and trigger spoken prompts. A rougher one is shown but does not decide anything,
     * because those decisions cannot be taken back (the route index only moves forward, and
     * arrival ends navigation).
     */
    public static final float USABLE_ACCURACY_M = 50f;
    /** A fix rougher than this neither starts nor resets the off-route timer. */
    public static final float OFF_ROUTE_MAX_ACCURACY_M = 100f;
    /** Off route means farther from the route than this many times the fix's accuracy (and 50 m). */
    public static final double OFF_ROUTE_ACCURACY_FACTOR = 1.5;

    public interface TextProvider {
        String formatDistance(double meters, boolean japanese);
        String maneuverText(TurnCue.Maneuver maneuver, boolean japanese);
        String promptNow(String actionText, boolean japanese);
        String promptIn(String distText, String actionText, boolean japanese);
        String arrivedText(boolean japanese);
    }

    private static final TextProvider DEFAULT_TEXT_PROVIDER = new TextProvider() {
        @Override
        public String formatDistance(double meters, boolean japanese) {
            return GeoMath.formatDistance(meters, japanese);
        }

        @Override
        public String maneuverText(TurnCue.Maneuver maneuver, boolean japanese) {
            return localizeManeuver(maneuver, japanese);
        }

        @Override
        public String promptNow(String actionText, boolean japanese) {
            return japanese ? ("\u307e\u3082\u306a\u304f" + actionText) : (actionText + " now");
        }

        @Override
        public String promptIn(String distText, String actionText, boolean japanese) {
            return japanese ? (distText + "\u5148\u3001" + actionText) : ("In " + distText + ", " + actionText);
        }

        @Override
        public String arrivedText(boolean japanese) {
            return japanese ? "\u76ee\u7684\u5730\u4ed8\u8fd1\u306b\u5230\u7740\u3057\u307e\u3057\u305f" : "Arrived at destination";
        }
    };

    public static final class NavUpdate {
        public final boolean active;
        public final boolean arrived;
        public final boolean shouldReroute;
        public final TurnCue nextCue;
        public final double distanceToNextCueMeters;
        public final double remainingRouteMeters;
        public final boolean speakNow;
        public final String spokenPrompt;
        public final boolean offRoute;
        public final double offRouteMeters;
        public final boolean recordedPointAdded;
        public final double recordedLat;
        public final double recordedLon;
        public final int nearestTrackIndex;

        public NavUpdate(
                boolean active,
                boolean arrived,
                boolean shouldReroute,
                TurnCue nextCue,
                double distanceToNextCueMeters,
                double remainingRouteMeters,
                boolean speakNow,
                String spokenPrompt
        ) {
            this(active, arrived, shouldReroute, nextCue, distanceToNextCueMeters, remainingRouteMeters,
                    speakNow, spokenPrompt, false, 0.0, false, 0.0, 0.0, -1);
        }

        public NavUpdate(
                boolean active,
                boolean arrived,
                boolean shouldReroute,
                TurnCue nextCue,
                double distanceToNextCueMeters,
                double remainingRouteMeters,
                boolean speakNow,
                String spokenPrompt,
                boolean offRoute,
                double offRouteMeters,
                boolean recordedPointAdded,
                double recordedLat,
                double recordedLon
        ) {
            this(active, arrived, shouldReroute, nextCue, distanceToNextCueMeters, remainingRouteMeters,
                    speakNow, spokenPrompt, offRoute, offRouteMeters, recordedPointAdded,
                    recordedLat, recordedLon, -1);
        }

        public NavUpdate(
                boolean active,
                boolean arrived,
                boolean shouldReroute,
                TurnCue nextCue,
                double distanceToNextCueMeters,
                double remainingRouteMeters,
                boolean speakNow,
                String spokenPrompt,
                boolean offRoute,
                double offRouteMeters,
                boolean recordedPointAdded,
                double recordedLat,
                double recordedLon,
                int nearestTrackIndex
        ) {
            this.active = active;
            this.arrived = arrived;
            this.shouldReroute = shouldReroute;
            this.nextCue = nextCue;
            this.distanceToNextCueMeters = distanceToNextCueMeters;
            this.remainingRouteMeters = remainingRouteMeters;
            this.speakNow = speakNow;
            this.spokenPrompt = spokenPrompt;
            this.offRoute = offRoute;
            this.offRouteMeters = offRouteMeters;
            this.recordedPointAdded = recordedPointAdded;
            this.recordedLat = recordedLat;
            this.recordedLon = recordedLon;
            this.nearestTrackIndex = nearestTrackIndex;
        }
    }

    private GpxCodec.GpxRoute route;
    private double[] cumulativeMeters = new double[0];
    private int[] segmentIds = new int[0];
    private double totalRouteMeters;
    private boolean isLoopRoute;
    private double destLat;
    private double destLon;
    private boolean active;
    private boolean rerouteEnabled = true;
    private int currentTrackIndex;
    private long offRouteStartMs;
    private long lastRerouteMs;
    private int lastSpokenCueIndex = -1;
    private int lastSpokenStage; // 0=none, 1=200m, 2=35m
    private TextProvider textProvider = DEFAULT_TEXT_PROVIDER;
    private final List<double[]> recordedTrack = new ArrayList<double[]>();

    public synchronized void setTextProvider(TextProvider provider) {
        this.textProvider = provider != null ? provider : DEFAULT_TEXT_PROVIDER;
    }

    public synchronized void setRerouteEnabled(boolean enabled) {
        this.rerouteEnabled = enabled;
    }

    public synchronized boolean isRerouteEnabled() {
        return rerouteEnabled;
    }

    public synchronized void startDirect(double destLat, double destLon) {
        this.route = null;
        this.cumulativeMeters = new double[0];
        this.segmentIds = new int[0];
        this.totalRouteMeters = 0.0;
        this.isLoopRoute = false;
        this.destLat = destLat;
        this.destLon = destLon;
        this.active = true;
        this.rerouteEnabled = true;
        this.currentTrackIndex = 0;
        this.offRouteStartMs = 0L;
        this.lastRerouteMs = 0L;
        this.lastSpokenCueIndex = -1;
        this.lastSpokenStage = 0;
        this.recordedTrack.clear();
    }

    public synchronized void startRoute(GpxCodec.GpxRoute route, double destLat, double destLon) {
        this.route = route;
        this.destLat = destLat;
        this.destLon = destLon;
        prepareRouteMetrics(route, destLat, destLon);
        this.active = true;
        this.rerouteEnabled = true;
        this.currentTrackIndex = 0;
        this.offRouteStartMs = 0L;
        this.lastRerouteMs = 0L;
        this.lastSpokenCueIndex = -1;
        this.lastSpokenStage = 0;
        this.recordedTrack.clear();
    }

    public synchronized void updateRouteAfterReroute(GpxCodec.GpxRoute newRoute, long nowMs) {
        this.route = newRoute;
        prepareRouteMetrics(newRoute, destLat, destLon);
        this.currentTrackIndex = 0;
        this.offRouteStartMs = 0L;
        this.lastRerouteMs = nowMs;
        this.lastSpokenCueIndex = -1;
        this.lastSpokenStage = 0;
    }

    private void prepareRouteMetrics(GpxCodec.GpxRoute r, double dLat, double dLon) {
        if (r == null || r.getTrackPoints().isEmpty()) {
            this.cumulativeMeters = new double[0];
            this.segmentIds = new int[0];
            this.totalRouteMeters = 0.0;
            this.isLoopRoute = false;
            return;
        }
        List<double[]> pts = r.getTrackPoints();
        int n = pts.size();
        this.cumulativeMeters = new double[n];
        this.segmentIds = new int[n];

        List<List<double[]>> segments = r.getTrackSegments();
        double running = 0.0;
        if (segments != null && segments.size() > 1) {
            int idx = 0;
            for (int s = 0; s < segments.size(); s++) {
                List<double[]> seg = segments.get(s);
                if (seg == null || seg.isEmpty()) {
                    continue;
                }
                for (int j = 0; j < seg.size() && idx < n; j++) {
                    segmentIds[idx] = s;
                    if (j > 0) {
                        double[] prev = seg.get(j - 1);
                        double[] curr = seg.get(j);
                        double d = GeoMath.haversineMeters(prev[0], prev[1], curr[0], curr[1]);
                        if (!Double.isNaN(d) && !Double.isInfinite(d)) {
                            running += d;
                        }
                    }
                    cumulativeMeters[idx] = running;
                    idx++;
                }
            }
            while (idx < n) {
                segmentIds[idx] = segments.size();
                cumulativeMeters[idx] = running;
                idx++;
            }
        } else {
            cumulativeMeters[0] = 0.0;
            segmentIds[0] = 0;
            for (int i = 1; i < n; i++) {
                double[] prev = pts.get(i - 1);
                double[] curr = pts.get(i);
                double d = GeoMath.haversineMeters(prev[0], prev[1], curr[0], curr[1]);
                if (!Double.isNaN(d) && !Double.isInfinite(d)) {
                    running += d;
                }
                segmentIds[i] = 0;
                cumulativeMeters[i] = running;
            }
        }
        this.totalRouteMeters = running;

        double[] first = pts.get(0);
        double[] last = pts.get(n - 1);
        double startToDest = GeoMath.haversineMeters(first[0], first[1], dLat, dLon);
        double startToEnd = GeoMath.haversineMeters(first[0], first[1], last[0], last[1]);
        this.isLoopRoute = n >= 4
                && running > 50.0
                && ((!Double.isNaN(startToDest) && startToDest <= 50.0)
                || (!Double.isNaN(startToEnd) && startToEnd <= 50.0));
    }

    public synchronized void stop() {
        this.active = false;
        this.offRouteStartMs = 0L;
    }

    public synchronized boolean isActive() {
        return active;
    }

    public synchronized GpxCodec.GpxRoute getRoute() {
        return route;
    }

    public synchronized List<double[]> getRecordedTrackSnapshot() {
        return new ArrayList<double[]>(recordedTrack);
    }

    public synchronized int getRecordedTrackCount() {
        return recordedTrack.size();
    }

    public synchronized NavUpdate onLocation(double lat, double lon, double ele, long nowMs, boolean japanese) {
        return onLocation(lat, lon, ele, nowMs, nowMs, japanese);
    }

    public synchronized NavUpdate onLocation(
            double lat,
            double lon,
            double ele,
            long monotonicNowMs,
            long utcTimeMs,
            boolean japanese
    ) {
        return onLocation(lat, lon, ele, monotonicNowMs, utcTimeMs, japanese, true);
    }

    public synchronized NavUpdate onLocation(
            double lat,
            double lon,
            double ele,
            long monotonicNowMs,
            long utcTimeMs,
            boolean japanese,
            boolean record
    ) {
        return onLocation(lat, lon, 0f, ele, monotonicNowMs, utcTimeMs, japanese, record);
    }

    /**
     * @param accM   accuracy of the fix in meters (0: treated as sharp)
     * @param record whether the point may go into the recorded track; false for a position the
     *               user set by hand, which moves the guidance on but was not walked as a line
     */
    public synchronized NavUpdate onLocation(
            double lat,
            double lon,
            float accM,
            double ele,
            long monotonicNowMs,
            long utcTimeMs,
            boolean japanese,
            boolean record
    ) {
        if (!active) {
            return new NavUpdate(false, false, false, null, 0.0, 0.0, false, "");
        }

        boolean pointAdded = false;
        if (record) {
            boolean first = recordedTrack.isEmpty();
            double step = Double.NaN;
            if (!first) {
                double[] last = recordedTrack.get(recordedTrack.size() - 1);
                step = GeoMath.haversineMeters(last[0], last[1], lat, lon);
            }
            if (TrackRecordPolicy.shouldRecord(first, accM, step)) {
                recordedTrack.add(new double[] { lat, lon, ele, (double) utcTimeMs });
                pointAdded = true;
            }
        }

        boolean usable = accM <= USABLE_ACCURACY_M;
        double distToDest = GeoMath.haversineMeters(lat, lon, destLat, destLon);
        if (route == null || route.getTrackPoints().isEmpty()) {
            if (usable && !Double.isNaN(distToDest) && distToDest <= ARRIVAL_RADIUS_METERS) {
                return new NavUpdate(true, true, false, null, 0.0, 0.0, true,
                        textProvider.arrivedText(japanese), false, 0.0, pointAdded, lat, lon);
            }
            return new NavUpdate(true, false, false, null, distToDest, distToDest,
                    false, "", false, 0.0, pointAdded, lat, lon);
        }

        List<double[]> pts = route.getTrackPoints();
        if (usable) {
            // A rough fix could snap ahead, and the index never moves back: hold it instead.
            currentTrackIndex = findClosestIndexForward(lat, lon, pts, currentTrackIndex, isLoopRoute);
        }

        boolean loopHalfReached = !isLoopRoute
                || currentTrackIndex >= pts.size() / 2
                || (totalRouteMeters > 0.0 && cumulativeMeters[currentTrackIndex] >= totalRouteMeters * 0.5);
        if (usable && loopHalfReached && !Double.isNaN(distToDest) && distToDest <= ARRIVAL_RADIUS_METERS) {
            return new NavUpdate(true, true, false, null, 0.0, 0.0, true,
                    textProvider.arrivedText(japanese), false, 0.0, pointAdded, lat, lon,
                    currentTrackIndex);
        }

        double snapToCurr = GeoMath.haversineMeters(
                lat, lon, pts.get(currentTrackIndex)[0], pts.get(currentTrackIndex)[1]);
        if (Double.isNaN(snapToCurr)) {
            snapToCurr = 0.0;
        }
        double remaining = Math.max(0.0, snapToCurr + Math.max(0.0, totalRouteMeters - cumulativeMeters[currentTrackIndex]));

        double offDist = computeLocalOffRouteMeters(lat, lon, pts, segmentIds, currentTrackIndex);
        boolean judgeOffRoute = accM <= OFF_ROUTE_MAX_ACCURACY_M;
        double offThreshold = Math.max(OFF_ROUTE_THRESHOLD_METERS, accM * OFF_ROUTE_ACCURACY_FACTOR);
        boolean isOffRoute = judgeOffRoute && !Double.isNaN(offDist) && offDist > offThreshold;
        boolean shouldReroute = false;
        if (!judgeOffRoute) {
            // Too rough to tell: the off-route timer neither starts nor resets.
        } else if (isOffRoute) {
            if (offRouteStartMs == 0L) {
                offRouteStartMs = monotonicNowMs;
            } else if (rerouteEnabled
                    && monotonicNowMs - offRouteStartMs >= OFF_ROUTE_DURATION_MS
                    && (lastRerouteMs == 0L || monotonicNowMs - lastRerouteMs >= REROUTE_COOLDOWN_MS)) {
                shouldReroute = true;
                lastRerouteMs = monotonicNowMs;
                offRouteStartMs = 0L;
            }
        } else {
            offRouteStartMs = 0L;
        }

        TurnCue nextCue = null;
        int nextCueIdx = -1;
        List<TurnCue> cues = route.getTurnCues();
        for (int i = 0; i < cues.size(); i++) {
            TurnCue cue = cues.get(i);
            if (cue.getManeuver() == TurnCue.Maneuver.START) {
                continue;
            }
            if (cue.getTrackIndex() >= currentTrackIndex) {
                nextCue = cue;
                nextCueIdx = i;
                break;
            }
        }

        double distToCue;
        if (nextCue != null) {
            int cueIdx = Math.max(currentTrackIndex, Math.min(pts.size() - 1, nextCue.getTrackIndex()));
            double alongRoute = cumulativeMeters[cueIdx] - cumulativeMeters[currentTrackIndex];
            distToCue = Math.max(0.0, snapToCurr + Math.max(0.0, alongRoute));
        } else {
            distToCue = remaining;
        }

        boolean speakNow = false;
        String prompt = "";
        if (usable && nextCue != null && nextCueIdx >= 0) {
            int stage = 0;
            if (distToCue <= 35.0) {
                stage = 2;
            } else if (distToCue <= 200.0) {
                stage = 1;
            }
            if (stage > 0 && (nextCueIdx != lastSpokenCueIndex || stage > lastSpokenStage)) {
                lastSpokenCueIndex = nextCueIdx;
                lastSpokenStage = stage;
                speakNow = true;
                prompt = buildSpokenPrompt(textProvider, nextCue, distToCue, stage, japanese);
            }
        }

        return new NavUpdate(true, false, shouldReroute, nextCue, distToCue, remaining,
                speakNow, prompt, isOffRoute, isOffRoute ? offDist : 0.0, pointAdded, lat, lon,
                currentTrackIndex);
    }

    private static String buildSpokenPrompt(
            TextProvider tp, TurnCue cue, double distMeters, int stage, boolean japanese) {
        String action = tp.maneuverText(cue.getManeuver(), japanese);
        if (stage == 2) {
            return tp.promptNow(action, japanese);
        }
        // A voice reads "ft" and "mi" badly, so miles are spelled out.
        String distText = GeoMath.isImperial()
                ? GeoMath.formatSpokenDistance(distMeters, japanese)
                : tp.formatDistance(distMeters, japanese);
        return tp.promptIn(distText, action, japanese);
    }

    public static String localizeManeuver(TurnCue.Maneuver m, boolean japanese) {
        if (m == null) {
            return japanese ? "直進" : "Continue straight";
        }
        switch (m) {
            case LEFT:
                return japanese ? "左折" : "Turn left";
            case SLIGHT_LEFT:
                return japanese ? "やや左へ" : "Bear left";
            case SHARP_LEFT:
                return japanese ? "大きく左折" : "Sharp left";
            case RIGHT:
                return japanese ? "右折" : "Turn right";
            case SLIGHT_RIGHT:
                return japanese ? "やや右へ" : "Bear right";
            case SHARP_RIGHT:
                return japanese ? "大きく右折" : "Sharp right";
            case UTURN:
                return japanese ? "Uターン" : "Make a U-turn";
            case ROUNDABOUT:
                return japanese ? "ロータリーへ" : "Enter roundabout";
            case ARRIVE:
                return japanese ? "目的地" : "Arrive";
            case START:
                return japanese ? "出発" : "Start";
            case STRAIGHT:
            default:
                return japanese ? "直進" : "Continue straight";
        }
    }

    public static String arrowForManeuver(TurnCue.Maneuver m) {
        if (m == null) {
            return "↑";
        }
        switch (m) {
            case LEFT:
                return "←";
            case SLIGHT_LEFT:
                return "↖";
            case SHARP_LEFT:
                return "↙";
            case RIGHT:
                return "→";
            case SLIGHT_RIGHT:
                return "↗";
            case SHARP_RIGHT:
                return "↘";
            case UTURN:
                return "↶";
            case ROUNDABOUT:
                return "⟳";
            case ARRIVE:
                return "⚑";
            case START:
            case STRAIGHT:
            default:
                return "↑";
        }
    }

    private static int findClosestIndexForward(
            double lat, double lon, List<double[]> pts, int startIdx, boolean isLoopRoute) {
        if (pts.isEmpty()) {
            return 0;
        }
        int n = pts.size();
        int maxSearchIdx = n - 1;
        if (isLoopRoute && startIdx < n / 4) {
            // Do not allow snapping straight onto the loop destination tail while near the start.
            maxSearchIdx = Math.max(startIdx, (n * 3) / 4);
        }
        int from = Math.max(0, Math.min(startIdx, maxSearchIdx));
        int localTo = Math.min(maxSearchIdx, from + 80);

        int bestIdx = from;
        double bestDist = Double.POSITIVE_INFINITY;
        for (int i = from; i <= localTo; i++) {
            double[] p = pts.get(i);
            double d = GeoMath.haversineMeters(lat, lon, p[0], p[1]);
            if (d < bestDist) {
                bestDist = d;
                bestIdx = i;
            }
        }

        if (bestDist > 40.0 && localTo < maxSearchIdx) {
            int wideBestIdx = bestIdx;
            double wideBestDist = bestDist;
            for (int i = localTo + 1; i <= maxSearchIdx; i++) {
                double[] p = pts.get(i);
                double d = GeoMath.haversineMeters(lat, lon, p[0], p[1]);
                if (d < wideBestDist) {
                    wideBestDist = d;
                    wideBestIdx = i;
                }
            }
            if (wideBestDist <= 50.0 && wideBestDist < bestDist) {
                return wideBestIdx;
            }
        }
        return bestIdx;
    }

    private static double computeLocalOffRouteMeters(
            double lat, double lon, List<double[]> pts, int[] segmentIds, int currentIdx) {
        if (pts.isEmpty()) {
            return Double.NaN;
        }
        if (pts.size() == 1) {
            return GeoMath.haversineMeters(lat, lon, pts.get(0)[0], pts.get(0)[1]);
        }
        int from = Math.max(1, currentIdx - 10);
        int to = Math.min(pts.size() - 1, currentIdx + 80);
        double minDist = Double.POSITIVE_INFINITY;
        for (int i = from; i <= to; i++) {
            if (segmentIds.length == pts.size() && segmentIds[i - 1] != segmentIds[i]) {
                continue;
            }
            double[] a = pts.get(i - 1);
            double[] b = pts.get(i);
            double d = GeoMath.distanceToSegmentMeters(lat, lon, a[0], a[1], b[0], b[1]);
            if (!Double.isNaN(d) && d < minDist) {
                minDist = d;
            }
        }
        if (Double.isInfinite(minDist)) {
            double[] cur = pts.get(Math.max(0, Math.min(currentIdx, pts.size() - 1)));
            return GeoMath.haversineMeters(lat, lon, cur[0], cur[1]);
        }
        return minDist;
    }
}
