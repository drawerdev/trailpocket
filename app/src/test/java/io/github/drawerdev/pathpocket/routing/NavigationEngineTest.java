// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.routing;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.GpxCodec;
import io.github.drawerdev.pathpocket.core.TurnCue;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link NavigationEngine}.
 */
public class NavigationEngineTest {

    private static GpxCodec.GpxRoute buildNorthboundRoute(List<TurnCue> cues) {
        List<double[]> points = new ArrayList<double[]>();
        for (int i = 0; i <= 10; i++) {
            points.add(new double[] { i * 0.001, 0.0, 10.0 });
        }
        double totalMeters = GeoMath.haversineMeters(0.0, 0.0, 0.01, 0.0);
        return new GpxCodec.GpxRoute(points, cues, totalMeters);
    }

    @Test
    public void handSetPointMovesGuidanceButIsNotRecorded() {
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(buildNorthboundRoute(new ArrayList<TurnCue>()), 0.01, 0.0);

        NavigationEngine.NavUpdate walked = engine.onLocation(0.001, 0.0, 0.0, 100_000L, 1L, false, true);
        assertTrue(walked.recordedPointAdded);
        assertEquals(1, engine.getRecordedTrackCount());

        NavigationEngine.NavUpdate handSet = engine.onLocation(0.005, 0.0, Double.NaN, 101_000L, 2L, false, false);
        assertFalse(handSet.recordedPointAdded);
        assertEquals(1, engine.getRecordedTrackCount());
        // Guidance still follows the hand-set point: the remaining distance shrank.
        assertTrue(handSet.remainingRouteMeters < walked.remainingRouteMeters);
    }

    @Test
    public void inactiveEngineReturnsInactiveUpdate() {
        NavigationEngine engine = new NavigationEngine();
        assertFalse(engine.isActive());

        NavigationEngine.NavUpdate update = engine.onLocation(0.0, 0.0, 0.0, 1000L, false);
        assertFalse(update.active);
        assertFalse(update.arrived);
        assertFalse(update.shouldReroute);
        assertFalse(update.speakNow);
        assertEquals("", update.spokenPrompt);
        assertNull(update.nextCue);
        assertTrue(engine.getRecordedTrackSnapshot().isEmpty());
    }

    @Test
    public void startRoute_tracksRemainingAndDetectsArrivalWithinRadius() {
        NavigationEngine engine = new NavigationEngine();
        double destLat = 0.01;
        double destLon = 0.0;
        TurnCue arriveCue = new TurnCue(destLat, destLon, 10, TurnCue.Maneuver.ARRIVE,
                "Arrive", "", GeoMath.haversineMeters(0.0, 0.0, destLat, destLon));
        GpxCodec.GpxRoute route = buildNorthboundRoute(Arrays.asList(arriveCue));

        engine.startRoute(route, destLat, destLon);
        assertTrue(engine.isActive());
        assertNotNull(engine.getRoute());

        // ~30 m before destination (outside ARRIVAL_RADIUS_METERS = 25 m)
        double outsideLat = destLat - 0.00027;
        double outsideDist = GeoMath.haversineMeters(outsideLat, destLon, destLat, destLon);
        assertTrue(outsideDist > NavigationEngine.ARRIVAL_RADIUS_METERS);

        NavigationEngine.NavUpdate approaching = engine.onLocation(outsideLat, destLon, 12.0, 100_000L, false);
        assertTrue(approaching.active);
        assertFalse(approaching.arrived);
        assertEquals(outsideDist, approaching.remainingRouteMeters, 1.0);

        // ~20 m before destination (inside ARRIVAL_RADIUS_METERS = 25 m)
        double insideLat = destLat - 0.00018;
        double insideDist = GeoMath.haversineMeters(insideLat, destLon, destLat, destLon);
        assertTrue(insideDist <= NavigationEngine.ARRIVAL_RADIUS_METERS);

        NavigationEngine.NavUpdate arrivedEn = engine.onLocation(insideLat, destLon, 12.0, 101_000L, false);
        assertTrue(arrivedEn.active);
        assertTrue(arrivedEn.arrived);
        assertFalse(arrivedEn.shouldReroute);
        assertEquals(0.0, arrivedEn.remainingRouteMeters, 1e-6);
        assertTrue(arrivedEn.speakNow);
        assertEquals("Arrived at destination", arrivedEn.spokenPrompt);

        // Japanese arrival prompt
        NavigationEngine.NavUpdate arrivedJa = engine.onLocation(destLat, destLon, 12.0, 102_000L, true);
        assertTrue(arrivedJa.arrived);
        assertEquals("\u76ee\u7684\u5730\u4ed8\u8fd1\u306b\u5230\u7740\u3057\u307e\u3057\u305f", arrivedJa.spokenPrompt);

        engine.stop();
        assertFalse(engine.isActive());
    }

    private static NavigationEngine.NavUpdate at(NavigationEngine engine, double lat, double lon,
            float accM, long nowMs) {
        return engine.onLocation(lat, lon, accM, 0.0, nowMs, nowMs, false, true);
    }

    @Test
    public void roughFixDoesNotArrive() {
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(buildNorthboundRoute(new ArrayList<TurnCue>()), 0.01, 0.0);
        // Right on the destination, but only to within 150 m: navigation must not end.
        assertFalse(at(engine, 0.01, 0.0, 150f, 100_000L).arrived);
        assertTrue(engine.isActive());
        assertTrue(at(engine, 0.01, 0.0, 10f, 101_000L).arrived);
    }

    @Test
    public void roughFixDoesNotArriveOnDirectGuide() {
        NavigationEngine engine = new NavigationEngine();
        engine.startDirect(0.01, 0.0);
        assertFalse(at(engine, 0.01, 0.0, 120f, 100_000L).arrived);
        assertTrue(at(engine, 0.01, 0.0, 30f, 101_000L).arrived);
    }

    @Test
    public void roughFixDoesNotMoveProgressOn() {
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(buildNorthboundRoute(new ArrayList<TurnCue>()), 0.01, 0.0);
        NavigationEngine.NavUpdate start = at(engine, 0.001, 0.0, 5f, 100_000L);
        // A rough fix far ahead along the route: the index stays.
        NavigationEngine.NavUpdate rough = at(engine, 0.006, 0.0, 90f, 101_000L);
        assertEquals(start.nearestTrackIndex, rough.nearestTrackIndex);
        // A sharp fix there moves it on.
        NavigationEngine.NavUpdate sharp = at(engine, 0.006, 0.0, 8f, 102_000L);
        assertTrue(sharp.nearestTrackIndex > start.nearestTrackIndex);
    }

    @Test
    public void roughFixNeitherStartsNorResetsOffRouteTimer() {
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(buildNorthboundRoute(new ArrayList<TurnCue>()), 0.01, 0.0);
        double offLon = 0.0006; // ~67 m east of the route
        // 150 m fixes far off the route: not judged at all.
        assertFalse(at(engine, 0.002, 0.003, 150f, 100_000L).offRoute);
        assertFalse(at(engine, 0.002, 0.003, 150f, 110_000L).shouldReroute);
        // Sharp fixes start the timer; a rough one in between does not reset it.
        assertFalse(at(engine, 0.002, offLon, 5f, 120_000L).shouldReroute);
        assertFalse(at(engine, 0.002, 0.0, 150f, 123_000L).shouldReroute);
        assertTrue(at(engine, 0.002, offLon, 5f, 125_000L).shouldReroute);
    }

    @Test
    public void offRouteMarginGrowsWithAccuracy() {
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(buildNorthboundRoute(new ArrayList<TurnCue>()), 0.01, 0.0);
        double offLon = 0.0006; // ~67 m east of the route
        // With 50 m accuracy the margin is 75 m: 67 m off is not off route.
        assertFalse(at(engine, 0.002, offLon, 50f, 100_000L).offRoute);
        assertTrue(at(engine, 0.002, offLon, 20f, 101_000L).offRoute);
    }

    @Test
    public void roughFixDoesNotSpeak() {
        NavigationEngine engine = new NavigationEngine();
        TurnCue left = new TurnCue(0.005, 0.0, 5, TurnCue.Maneuver.LEFT, "Left", "",
                GeoMath.haversineMeters(0.0, 0.0, 0.005, 0.0));
        engine.startRoute(buildNorthboundRoute(Arrays.asList(left)), 0.01, 0.0);
        at(engine, 0.0035, 0.0, 5f, 100_000L);
        // ~10 m before the turn, but rough: no "now" prompt yet.
        assertFalse(at(engine, 0.0049, 0.0, 80f, 101_000L).speakNow);
        // Once sharp, it speaks.
        assertTrue(at(engine, 0.0049, 0.0, 6f, 102_000L).speakNow);
    }

    @Test
    public void roughFixIsNotRecorded() {
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(buildNorthboundRoute(new ArrayList<TurnCue>()), 0.01, 0.0);
        assertTrue(at(engine, 0.001, 0.0, 10f, 100_000L).recordedPointAdded);
        assertFalse(at(engine, 0.002, 0.0, 90f, 101_000L).recordedPointAdded);
        assertTrue(at(engine, 0.002, 0.0, 20f, 102_000L).recordedPointAdded);
    }

    @Test
    public void offRoute_requiresThresholdDistanceDurationAndCooldown() {
        NavigationEngine engine = new NavigationEngine();
        GpxCodec.GpxRoute route = buildNorthboundRoute(new ArrayList<TurnCue>());
        engine.startRoute(route, 0.01, 0.0);

        // ~33 m east of route: within 50 m threshold, never triggers reroute even after >= 5000 ms
        double nearLon = 0.0003;
        assertTrue(GeoMath.haversineMeters(0.002, 0.0, 0.002, nearLon) < NavigationEngine.OFF_ROUTE_THRESHOLD_METERS);
        assertFalse(engine.onLocation(0.002, nearLon, 0.0, 100_000L, false).shouldReroute);
        assertFalse(engine.onLocation(0.002, nearLon, 0.0, 106_000L, false).shouldReroute);

        // ~67 m east of route: exceeds 50 m threshold
        double offLon = 0.0006;
        assertTrue(GeoMath.haversineMeters(0.002, 0.0, 0.002, offLon) > NavigationEngine.OFF_ROUTE_THRESHOLD_METERS);

        // First off-route sample starts timer at t = 110_000
        assertFalse(engine.onLocation(0.002, offLon, 0.0, 110_000L, false).shouldReroute);
        // 4999 ms later: still below 5000 ms duration
        assertFalse(engine.onLocation(0.002, offLon, 0.0, 114_999L, false).shouldReroute);

        // Returning within 50 m resets the off-route timer
        assertFalse(engine.onLocation(0.002, nearLon, 0.0, 115_000L, false).shouldReroute);

        // Going off-route again at t = 116_000 requires a fresh 5000 ms
        assertFalse(engine.onLocation(0.002, offLon, 0.0, 116_000L, false).shouldReroute);
        assertFalse(engine.onLocation(0.002, offLon, 0.0, 120_999L, false).shouldReroute);

        // At t = 121_000 (5000 ms continuous off-route), reroute triggers
        NavigationEngine.NavUpdate reroute1 = engine.onLocation(0.002, offLon, 0.0, 121_000L, false);
        assertTrue(reroute1.shouldReroute);

        // Apply updated route at t = 121_000; cooldown is 15000 ms until t = 136_000
        engine.updateRouteAfterReroute(route, 121_000L);

        // Start going off-route again at t = 122_000
        assertFalse(engine.onLocation(0.002, offLon, 0.0, 122_000L, false).shouldReroute);
        // At t = 128_000: duration >= 5000 ms (6000 ms), but cooldown < 15000 ms (7000 ms)
        assertFalse(engine.onLocation(0.002, offLon, 0.0, 128_000L, false).shouldReroute);
        // At t = 135_999: 14999 ms since last reroute, still in cooldown
        assertFalse(engine.onLocation(0.002, offLon, 0.0, 135_999L, false).shouldReroute);

        // At t = 136_000: 15000 ms cooldown satisfied and off-route duration >= 5000 ms
        NavigationEngine.NavUpdate reroute2 = engine.onLocation(0.002, offLon, 0.0, 136_000L, false);
        assertTrue(reroute2.shouldReroute);
    }

    @Test
    public void ttsPrompts_triggerAtStage1AndStage2WithoutRepeatingSameStage() {
        NavigationEngine engine = new NavigationEngine();
        TurnCue rightTurn = new TurnCue(0.005, 0.0, 5, TurnCue.Maneuver.RIGHT,
                "Turn right", "Main St", GeoMath.haversineMeters(0.0, 0.0, 0.005, 0.0));
        TurnCue leftTurn = new TurnCue(0.009, 0.0, 9, TurnCue.Maneuver.LEFT,
                "Turn left", "Oak St", GeoMath.haversineMeters(0.0, 0.0, 0.009, 0.0));
        GpxCodec.GpxRoute route = buildNorthboundRoute(Arrays.asList(rightTurn, leftTurn));

        engine.startRoute(route, 0.01, 0.0);

        // ~333.6 m before rightTurn (> 200 m): no prompt
        NavigationEngine.NavUpdate far = engine.onLocation(0.002, 0.0, 0.0, 100_000L, false);
        assertFalse(far.speakNow);
        assertEquals("", far.spokenPrompt);
        assertEquals(rightTurn, far.nextCue);

        // ~155.7 m before rightTurn (<= 200 m, > 35 m): stage 1 triggers once
        NavigationEngine.NavUpdate stage1 = engine.onLocation(0.0036, 0.0, 0.0, 101_000L, false);
        assertTrue(stage1.speakNow);
        assertTrue(stage1.spokenPrompt.startsWith("In "));
        assertTrue(stage1.spokenPrompt.endsWith("Turn right"));

        // ~89.0 m before rightTurn (still stage 1 for same cue): must not repeat
        NavigationEngine.NavUpdate stage1Repeat = engine.onLocation(0.0042, 0.0, 0.0, 102_000L, false);
        assertFalse(stage1Repeat.speakNow);
        assertEquals("", stage1Repeat.spokenPrompt);

        // ~27.8 m before rightTurn (<= 35 m): stage 2 triggers once
        NavigationEngine.NavUpdate stage2 = engine.onLocation(0.00475, 0.0, 0.0, 103_000L, false);
        assertTrue(stage2.speakNow);
        assertEquals("Turn right now", stage2.spokenPrompt);

        // ~11.1 m before rightTurn (still stage 2 for same cue): must not repeat
        NavigationEngine.NavUpdate stage2Repeat = engine.onLocation(0.0049, 0.0, 0.0, 104_000L, false);
        assertFalse(stage2Repeat.speakNow);
        assertEquals("", stage2Repeat.spokenPrompt);

        // Advance past rightTurn to index 6 -> next cue becomes leftTurn (~311 m away)
        NavigationEngine.NavUpdate nextCueFar = engine.onLocation(0.0062, 0.0, 0.0, 105_000L, true);
        assertEquals(leftTurn, nextCueFar.nextCue);
        assertFalse(nextCueFar.speakNow);

        // ~155.7 m before leftTurn in Japanese: stage 1 triggers for new cue
        NavigationEngine.NavUpdate nextCueStage1 = engine.onLocation(0.0076, 0.0, 0.0, 106_000L, true);
        assertTrue(nextCueStage1.speakNow);
        assertTrue(nextCueStage1.spokenPrompt.endsWith("\u5148\u3001\u5de6\u6298"));

        // ~22.2 m before leftTurn in Japanese: stage 2 triggers
        NavigationEngine.NavUpdate nextCueStage2 = engine.onLocation(0.0088, 0.0, 0.0, 107_000L, true);
        assertTrue(nextCueStage2.speakNow);
        assertEquals("\u307e\u3082\u306a\u304f\u5de6\u6298", nextCueStage2.spokenPrompt);
    }

    /** Vertex i of the dense northbound route is about 11.12 m * i from the start. */
    private static final double STEP_DEG = 0.0001;

    private static TurnCue cueAt(int index, TurnCue.Maneuver maneuver) {
        return new TurnCue(index * STEP_DEG, 0.0, index, maneuver, "", "",
                GeoMath.haversineMeters(0.0, 0.0, index * STEP_DEG, 0.0));
    }

    private static GpxCodec.GpxRoute denseRoute(TurnCue... cues) {
        List<double[]> points = new ArrayList<double[]>();
        for (int i = 0; i <= 400; i++) {
            points.add(new double[] { i * STEP_DEG, 0.0, 10.0 });
        }
        return new GpxCodec.GpxRoute(points, Arrays.asList(cues),
                GeoMath.haversineMeters(0.0, 0.0, 400 * STEP_DEG, 0.0));
    }

    private static NavigationEngine engineOn(TurnCue... cues) {
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(denseRoute(cues), 400 * STEP_DEG, 0.0);
        return engine;
    }

    private static NavigationEngine.NavUpdate fix(NavigationEngine engine, int index, float speed,
            boolean japanese) {
        return engine.onLocation(index * STEP_DEG, 0.0, 5f, 0.0, 100_000L, 1L, japanese, false, speed);
    }

    private static String firstPromptAt(int index, float speed) {
        return fix(engineOn(cueAt(100, TurnCue.Maneuver.RIGHT)), index, speed, false).spokenPrompt;
    }

    @Test
    public void nowPromptDistanceFollowsSpeed() {
        String now = "Turn right now";
        // Unknown, invalid and walking speeds: 35 m (vertex 97 is ~33 m before, 96 is ~44 m).
        for (float speed : new float[] { Float.NaN, -1f, Float.POSITIVE_INFINITY, 1.4f }) {
            assertEquals(now, firstPromptAt(97, speed));
            assertTrue(firstPromptAt(96, speed).startsWith("In "));
        }
        // Bicycle at 6 m/s: 60 m.
        assertEquals(now, firstPromptAt(95, 6f));
        assertTrue(firstPromptAt(94, 6f).startsWith("In "));
        // Capped at 100 m.
        assertEquals(now, firstPromptAt(92, 30f));
        assertTrue(firstPromptAt(90, 30f).startsWith("In "));
    }

    @Test
    public void closeTurnsAreAnnouncedTogether() {
        TurnCue right = cueAt(100, TurnCue.Maneuver.RIGHT);
        TurnCue straight = cueAt(102, TurnCue.Maneuver.STRAIGHT);
        TurnCue left = cueAt(104, TurnCue.Maneuver.LEFT);

        NavigationEngine.NavUpdate en = fix(engineOn(right, straight, left), 97, Float.NaN, false);
        assertEquals("Turn right now, then turn left", en.spokenPrompt);
        assertEquals(left, en.followingCue);
        assertEquals("\u307e\u3082\u306a\u304f\u53f3\u6298\u3001\u305d\u306e\u5148\u3059\u3050\u5de6\u6298",
                fix(engineOn(right, left), 97, Float.NaN, true).spokenPrompt);
        assertEquals("In 178 m, Turn right, then turn left",
                fix(engineOn(right, left), 84, Float.NaN, false).spokenPrompt);
        assertEquals("178 m\u5148\u3001\u53f3\u6298\u3001\u305d\u306e\u5148\u3059\u3050\u5de6\u6298",
                fix(engineOn(right, left), 84, Float.NaN, true).spokenPrompt);
    }

    @Test
    public void followingTurnNeedsSmallGapAndAPlainTurnFirst() {
        TurnCue right = cueAt(100, TurnCue.Maneuver.RIGHT);
        TurnCue left = cueAt(110, TurnCue.Maneuver.LEFT); // ~111 m later
        NavigationEngine.NavUpdate slow = fix(engineOn(right, left), 97, Float.NaN, false);
        assertNull(slow.followingCue);
        assertEquals("Turn right now", slow.spokenPrompt);
        assertEquals(left, fix(engineOn(right, left), 97, 10f, false).followingCue);

        TurnCue near = cueAt(102, TurnCue.Maneuver.LEFT);
        assertNull(fix(engineOn(cueAt(100, TurnCue.Maneuver.ARRIVE), near), 97, Float.NaN, false).followingCue);
        assertNull(fix(engineOn(cueAt(100, TurnCue.Maneuver.STRAIGHT), near), 97, Float.NaN, false).followingCue);
    }

    @Test
    public void announcedFollowingTurnSkipsEarlyPromptOnly() {
        NavigationEngine engine = engineOn(cueAt(100, TurnCue.Maneuver.RIGHT), cueAt(110, TurnCue.Maneuver.LEFT));
        assertEquals("Turn right now, then turn left", fix(engine, 97, 10f, false).spokenPrompt);
        // ~100 m before the left turn, now the next one: no early prompt.
        assertFalse(fix(engine, 101, Float.NaN, false).speakNow);
        assertEquals("Turn left now", fix(engine, 107, Float.NaN, false).spokenPrompt);
    }

    @Test
    public void longStraightIsAnnouncedAtStartAndEveryKilometer() {
        NavigationEngine engine = engineOn(cueAt(340, TurnCue.Maneuver.RIGHT));
        assertEquals("Continue for 3.8 km", fix(engine, 0, Float.NaN, false).spokenPrompt);
        // Standing still, then short of 1000 m.
        assertFalse(fix(engine, 0, Float.NaN, false).speakNow);
        assertFalse(fix(engine, 50, Float.NaN, false).speakNow);
        assertFalse(fix(engine, 89, Float.NaN, false).speakNow);
        assertEquals("\u3053\u306e\u5148 2.8 km\u3001\u9053\u306a\u308a\u3067\u3059",
                fix(engine, 90, Float.NaN, true).spokenPrompt);
        assertFalse(fix(engine, 90, Float.NaN, false).speakNow);
        assertTrue(fix(engine, 180, Float.NaN, false).speakNow);
        assertTrue(fix(engine, 270, Float.NaN, false).speakNow);
        // Within 400 m of the turn: nothing to say until the turn prompt.
        assertFalse(fix(engine, 310, Float.NaN, false).speakNow);
    }

    @Test
    public void longStraightIsAnnouncedAfterATurn() {
        NavigationEngine engine = engineOn(cueAt(10, TurnCue.Maneuver.RIGHT), cueAt(60, TurnCue.Maneuver.LEFT));
        assertTrue(fix(engine, 0, Float.NaN, false).spokenPrompt.startsWith("In "));
        assertEquals("Continue for 545 m", fix(engine, 11, Float.NaN, false).spokenPrompt);
    }

    @Test
    public void longStraightWaitsForASharpFixOnTheRoute() {
        NavigationEngine engine = engineOn(cueAt(340, TurnCue.Maneuver.RIGHT));
        NavigationEngine.NavUpdate off = engine.onLocation(0.0, 0.001, 5f, 0.0, 100_000L, 1L, false, false);
        assertTrue(off.offRoute);
        assertFalse(off.speakNow);
        assertFalse(at(engine, 0.0, 0.0, 80f, 101_000L).speakNow);
        assertTrue(at(engine, 0.0, 0.0, 5f, 102_000L).speakNow);
    }

    @Test
    public void longStraightIsAnnouncedAgainAfterReroute() {
        TurnCue right = cueAt(340, TurnCue.Maneuver.RIGHT);
        NavigationEngine engine = engineOn(right);
        assertTrue(fix(engine, 0, Float.NaN, false).speakNow);
        engine.updateRouteAfterReroute(denseRoute(right), 101_000L);
        assertTrue(fix(engine, 0, Float.NaN, false).speakNow);
    }

    private static final double METER_DEG = 1.0 / 111194.93;

    /** A route with vertices only at its corners, given as {north, east} in meters. */
    private static NavigationEngine cornerEngine(double[][] corners, TurnCue.Maneuver... turns) {
        List<double[]> points = new ArrayList<double[]>();
        for (double[] c : corners) {
            points.add(new double[] { c[0] * METER_DEG, c[1] * METER_DEG, 10.0 });
        }
        List<TurnCue> cues = new ArrayList<TurnCue>();
        for (int i = 0; i < turns.length; i++) {
            double[] p = points.get(i + 1);
            cues.add(new TurnCue(p[0], p[1], i + 1, turns[i], "", "", 0.0));
        }
        double[] last = points.get(points.size() - 1);
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(new GpxCodec.GpxRoute(points, cues, 0.0), last[0], last[1]);
        return engine;
    }

    private static NavigationEngine.NavUpdate atMeters(NavigationEngine engine, double north, double east) {
        return at(engine, north * METER_DEG, east * METER_DEG, 5f, 100_000L);
    }

    @Test
    public void distanceIsMeasuredAlongTheLineBetweenFarVertices() {
        double[][] corners = { { 0, 0 }, { 400, 0 }, { 400, 200 } };
        NavigationEngine engine = cornerEngine(corners, TurnCue.Maneuver.RIGHT);
        atMeters(engine, 0, 0);
        assertFalse(atMeters(engine, 190, 0).speakNow);
        assertEquals("In 199 m, Turn right", atMeters(engine, 201, 0).spokenPrompt);
        assertEquals(110.0, atMeters(engine, 290, 0).distanceToNextCueMeters, 1.0);
    }

    @Test
    public void cornerIsPassedShortlyAfterItAndStaysPassed() {
        double[][] corners = { { 0, 0 }, { 200, 0 }, { 200, 60 }, { 400, 60 } };
        NavigationEngine engine = cornerEngine(corners, TurnCue.Maneuver.RIGHT, TurnCue.Maneuver.LEFT);
        atMeters(engine, 180, 0);
        assertEquals(TurnCue.Maneuver.RIGHT, atMeters(engine, 200, 10).nextCue.getManeuver());
        NavigationEngine.NavUpdate passed = atMeters(engine, 200, 17);
        assertEquals(TurnCue.Maneuver.LEFT, passed.nextCue.getManeuver());
        assertEquals(43.0, passed.distanceToNextCueMeters, 1.0);
        // Jitter back behind the corner: the passed turn is not spoken again.
        for (double[] p : new double[][] { { 200, 5 }, { 190, 0 } }) {
            NavigationEngine.NavUpdate back = atMeters(engine, p[0], p[1]);
            assertEquals(TurnCue.Maneuver.LEFT, back.nextCue.getManeuver());
            assertFalse(back.spokenPrompt.contains("Turn right"));
        }
    }

    @Test
    public void longStraightAfterCornerDoesNotWaitForTheMiddleOfTheLeg() {
        double[][] corners = { { 0, 0 }, { 200, 0 }, { 200, 1000 } };
        NavigationEngine engine = cornerEngine(corners, TurnCue.Maneuver.RIGHT, TurnCue.Maneuver.ARRIVE);
        atMeters(engine, 180, 0);
        assertEquals("Continue for 980 m", atMeters(engine, 200, 20).spokenPrompt);
    }

    @Test
    public void uTurnIsNotPassedBeforeReachingIt() {
        double[][] corners = { { 0, 0 }, { 200, 0 }, { -100, 0 } };
        NavigationEngine engine = cornerEngine(corners, TurnCue.Maneuver.UTURN);
        NavigationEngine.NavUpdate before = atMeters(engine, 160, 0);
        assertEquals(TurnCue.Maneuver.UTURN, before.nextCue.getManeuver());
        assertEquals(40.0, before.distanceToNextCueMeters, 1.0);
        atMeters(engine, 180, 0);
        NavigationEngine.NavUpdate again = atMeters(engine, 160, 0);
        assertEquals(TurnCue.Maneuver.UTURN, again.nextCue.getManeuver());
        assertEquals(40.0, again.distanceToNextCueMeters, 1.0);
    }

    @Test
    public void startDirect_computesRemainingDistanceAndRecordsTrackWithFiveMeterSpacing() {
        NavigationEngine engine = new NavigationEngine();
        double destLat = 0.005;
        double destLon = 0.0;
        engine.startDirect(destLat, destLon);
        assertTrue(engine.isActive());
        assertNull(engine.getRoute());

        // Point 1 at origin: always recorded
        NavigationEngine.NavUpdate u1 = engine.onLocation(0.0, 0.0, 5.0, 100_000L, false);
        assertTrue(u1.active);
        assertFalse(u1.arrived);
        assertFalse(u1.shouldReroute);
        assertFalse(u1.speakNow);
        assertNull(u1.nextCue);
        double expectedDist1 = GeoMath.haversineMeters(0.0, 0.0, destLat, destLon);
        assertEquals(expectedDist1, u1.remainingRouteMeters, 1e-6);
        assertEquals(expectedDist1, u1.distanceToNextCueMeters, 1e-6);
        assertEquals(1, engine.getRecordedTrackSnapshot().size());

        // Move ~3.0 m north (< 5.0 m): not recorded
        double lat3m = 0.000027;
        assertTrue(GeoMath.haversineMeters(0.0, 0.0, lat3m, 0.0) < 5.0);
        NavigationEngine.NavUpdate u2 = engine.onLocation(lat3m, 0.0, 6.0, 101_000L, false);
        assertEquals(GeoMath.haversineMeters(lat3m, 0.0, destLat, destLon), u2.remainingRouteMeters, 1e-6);
        assertEquals(1, engine.getRecordedTrackSnapshot().size());

        // Move to ~6.0 m north of point 1 (>= 5.0 m from last recorded point): recorded
        double lat6m = 0.000054;
        assertTrue(GeoMath.haversineMeters(0.0, 0.0, lat6m, 0.0) >= 5.0);
        engine.onLocation(lat6m, 0.0, 7.0, 102_000L, false);
        List<double[]> snapshot = engine.getRecordedTrackSnapshot();
        assertEquals(2, snapshot.size());
        assertEquals(0.0, snapshot.get(0)[0], 1e-9);
        assertEquals(lat6m, snapshot.get(1)[0], 1e-9);
        assertEquals(7.0, snapshot.get(1)[2], 1e-9);

        // Mutating the snapshot does not affect internal track state
        snapshot.clear();
        assertEquals(2, engine.getRecordedTrackSnapshot().size());

        // Move inside arrival radius in direct mode
        NavigationEngine.NavUpdate arrived = engine.onLocation(destLat - 0.0001, destLon, 8.0, 103_000L, false);
        assertTrue(arrived.arrived);
        assertEquals(0.0, arrived.remainingRouteMeters, 1e-6);
        assertEquals(3, engine.getRecordedTrackSnapshot().size());
    }

    @Test
    public void loopRoute_doesNotArriveNearStartAndArrivesOnReturn() {
        List<double[]> pts = Arrays.asList(
                new double[] { 0.0, 0.0, 10.0 },
                new double[] { 0.001, 0.0, 10.0 },
                new double[] { 0.002, 0.0, 10.0 },
                new double[] { 0.002, 0.001, 10.0 },
                new double[] { 0.001, 0.001, 10.0 },
                new double[] { 0.0, 0.0, 10.0 }
        );
        double total = 0.0;
        for (int i = 1; i < pts.size(); i++) {
            total += GeoMath.haversineMeters(pts.get(i - 1)[0], pts.get(i - 1)[1], pts.get(i)[0], pts.get(i)[1]);
        }
        GpxCodec.GpxRoute loop = new GpxCodec.GpxRoute(pts, java.util.Collections.<TurnCue>emptyList(), total);
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(loop, 0.0, 0.0);

        // Near start/dest at index 0 (< 25 m): must NOT trigger arrival prematurely
        NavigationEngine.NavUpdate nearStart = engine.onLocation(0.00005, 0.0, 10.0, 1000L, false);
        assertFalse(nearStart.arrived);
        assertTrue(nearStart.remainingRouteMeters > 400.0);

        // Advance past halfway around the loop, then return to destination
        engine.onLocation(0.001, 0.0, 10.0, 2000L, false);
        engine.onLocation(0.002, 0.0, 10.0, 3000L, false);
        NavigationEngine.NavUpdate halfway = engine.onLocation(0.002, 0.001, 10.0, 4000L, false);
        assertFalse(halfway.arrived);

        NavigationEngine.NavUpdate returned = engine.onLocation(0.00005, 0.0, 10.0, 5000L, false);
        assertTrue(returned.arrived);
        assertEquals(0.0, returned.remainingRouteMeters, 1e-6);
    }

    @Test
    public void startCueSkippedAndAlongRouteDistanceToTurn() {
        List<double[]> pts = Arrays.asList(
                new double[] { 0.0, 0.0, 0.0 },
                new double[] { 0.001, 0.0, 0.0 },
                new double[] { 0.001, 0.002, 0.0 }
        );
        double d01 = GeoMath.haversineMeters(0.0, 0.0, 0.001, 0.0);
        double d12 = GeoMath.haversineMeters(0.001, 0.0, 0.001, 0.002);
        TurnCue startCue = new TurnCue(0.0, 0.0, 0, TurnCue.Maneuver.START, "Start", "", 0.0);
        TurnCue rightCue = new TurnCue(0.001, 0.0, 1, TurnCue.Maneuver.RIGHT, "Turn right", "", d01);
        TurnCue arriveCue = new TurnCue(0.001, 0.002, 2, TurnCue.Maneuver.ARRIVE, "Arrive", "", d01 + d12);

        GpxCodec.GpxRoute route = new GpxCodec.GpxRoute(
                pts, Arrays.asList(startCue, rightCue, arriveCue), d01 + d12);
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(route, 0.001, 0.002);

        NavigationEngine.NavUpdate u = engine.onLocation(0.0, 0.0, 0.0, 1000L, false);
        assertEquals(rightCue, u.nextCue);
        assertEquals(d01, u.distanceToNextCueMeters, 1.0);
    }

    @Test
    public void forwardTracking_doesNotRegressAndRecoversPastWindowAfterTunnel() {
        List<double[]> pts = new ArrayList<double[]>();
        double total = 0.0;
        for (int i = 0; i < 120; i++) {
            double lat = i * 0.0002;
            pts.add(new double[] { lat, 0.0, 10.0 });
            if (i > 0) {
                total += GeoMath.haversineMeters((i - 1) * 0.0002, 0.0, lat, 0.0);
            }
        }
        GpxCodec.GpxRoute route = new GpxCodec.GpxRoute(pts, java.util.Collections.<TurnCue>emptyList(), total);
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(route, pts.get(119)[0], 0.0);

        // Advance to index 10
        NavigationEngine.NavUpdate at10 = engine.onLocation(10 * 0.0002, 0.0, 10.0, 1000L, false);
        double remainingAt10 = total - GeoMath.haversineMeters(0.0, 0.0, 10 * 0.0002, 0.0);
        assertEquals(remainingAt10, at10.remainingRouteMeters, 2.0);

        // Bounce back toward index 2: currentTrackIndex must not regress below 10. The position is
        // held on the segment before it, so the remaining distance stops at vertex 9.
        NavigationEngine.NavUpdate bounced = engine.onLocation(2 * 0.0002, 0.0, 10.0, 2000L, false);
        assertEquals(10, bounced.nearestTrackIndex);
        assertEquals(total - GeoMath.haversineMeters(0.0, 0.0, 9 * 0.0002, 0.0),
                bounced.remainingRouteMeters, 2.0);

        // Jump directly to index 105 (> 80 vertices ahead, simulating exit from long tunnel)
        NavigationEngine.NavUpdate tunnelExit = engine.onLocation(105 * 0.0002, 0.0, 10.0, 3000L, false);
        assertTrue("Expected wide tunnel snap recovery, remaining was " + tunnelExit.remainingRouteMeters,
                tunnelExit.remainingRouteMeters < 350.0);
    }

    @Test
    public void multiSegmentOffRoute_ignoresGapBetweenSegments() {
        List<double[]> seg1 = Arrays.asList(
                new double[] { 0.0, 0.0, 0.0 },
                new double[] { 0.001, 0.0, 0.0 }
        );
        List<double[]> seg2 = Arrays.asList(
                new double[] { 0.010, 0.0, 0.0 },
                new double[] { 0.011, 0.0, 0.0 }
        );
        double d1 = GeoMath.haversineMeters(0.0, 0.0, 0.001, 0.0);
        double d2 = GeoMath.haversineMeters(0.010, 0.0, 0.011, 0.0);
        List<double[]> flat = new ArrayList<double[]>();
        flat.addAll(seg1);
        flat.addAll(seg2);
        GpxCodec.GpxRoute route = new GpxCodec.GpxRoute(
                flat,
                Arrays.asList(seg1, seg2),
                java.util.Collections.<TurnCue>emptyList(),
                d1 + d2);
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(route, 0.011, 0.0);

        // Point mid-way across the gap between seg1 and seg2 must measure distance to seg1 end (~444m), not 0m
        NavigationEngine.NavUpdate midGap = engine.onLocation(0.005, 0.0, 0.0, 1000L, false);
        assertTrue(midGap.offRoute);
        assertTrue("Expected offRouteMeters > 400m across segment gap, was " + midGap.offRouteMeters,
                midGap.offRouteMeters > 400.0);
    }

    @Test
    public void rerouteDisabled_reportsOffRouteWithoutTriggeringRerouteAndRecordsUtcTime() {
        GpxCodec.GpxRoute route = buildNorthboundRoute(java.util.Collections.<TurnCue>emptyList());
        NavigationEngine engine = new NavigationEngine();
        engine.startRoute(route, 0.01, 0.0);
        engine.setRerouteEnabled(false);
        assertFalse(engine.isRerouteEnabled());

        NavigationEngine.NavUpdate u1 = engine.onLocation(0.001, 0.001, 12.0, 10_000L, 1700000000000L, false);
        assertTrue(u1.recordedPointAdded);
        assertTrue(u1.offRoute);
        assertFalse(u1.shouldReroute);

        List<double[]> snap = engine.getRecordedTrackSnapshot();
        assertEquals(1, snap.size());
        assertEquals(4, snap.get(0).length);
        assertEquals(1700000000000.0, snap.get(0)[3], 1.0);

        NavigationEngine.NavUpdate u2 = engine.onLocation(0.001, 0.001, 12.0, 20_000L, 1700000010000L, false);
        assertTrue(u2.offRoute);
        assertFalse(u2.shouldReroute);

        engine.setRerouteEnabled(true);
        NavigationEngine.NavUpdate u3 = engine.onLocation(0.001, 0.001, 12.0, 21_000L, 1700000011000L, false);
        assertTrue(u3.shouldReroute);
    }
}
