// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link RoadGraphRouter}.
 */
public class RoadGraphRouterTest {

    @Test
    public void route_followsConnectedRoadsAndGeneratesTurnCues() {
        List<RoadGraphRouter.RoadWay> ways = Arrays.asList(
                new RoadGraphRouter.RoadWay(
                        new double[] { 35.0000, 135.0000, 35.0020, 135.0000 },
                        "residential", "North St", null, null, null, null),
                new RoadGraphRouter.RoadWay(
                        new double[] { 35.0020, 135.0000, 35.0020, 135.0025 },
                        "residential", "East Ave", null, null, null, null),
                new RoadGraphRouter.RoadWay(
                        new double[] { 35.0020, 135.0025, 35.0040, 135.0025 },
                        "residential", "Final Rd", null, null, null, null)
        );

        GpxCodec.GpxRoute route = RoadGraphRouter.route(
                ways, 35.0000, 135.0000, 35.0040, 135.0025, "foot", false);
        assertNotNull(route);
        assertTrue(route.getTrackPoints().size() >= 4);
        assertTrue(route.getTotalDistanceMeters() > 600.0 && route.getTotalDistanceMeters() < 750.0);

        List<TurnCue> cues = route.getTurnCues();
        assertNotNull(cues);
        boolean hasRightEastAve = false;
        boolean hasLeftFinalRd = false;
        boolean hasArrive = false;
        for (int i = 0; i < cues.size(); i++) {
            TurnCue cue = cues.get(i);
            if ((cue.getManeuver() == TurnCue.Maneuver.RIGHT || cue.getManeuver() == TurnCue.Maneuver.SHARP_RIGHT)
                    && "East Ave".equals(cue.getStreetName())) {
                hasRightEastAve = true;
            }
            if ((cue.getManeuver() == TurnCue.Maneuver.LEFT || cue.getManeuver() == TurnCue.Maneuver.SHARP_LEFT)
                    && "Final Rd".equals(cue.getStreetName())) {
                hasLeftFinalRd = true;
            }
            if (cue.getManeuver() == TurnCue.Maneuver.ARRIVE) {
                hasArrive = true;
            }
        }
        assertTrue("Expected right turn onto East Ave", hasRightEastAve);
        assertTrue("Expected left turn onto Final Rd", hasLeftFinalRd);
        assertTrue("Expected ARRIVE cue", hasArrive);
    }

    @Test
    public void route_bicycleAvoidsStepsAndReverseOnewayPrimaryWhileFootUsesSteps() {
        RoadGraphRouter.RoadWay stepsWay = new RoadGraphRouter.RoadWay(
                new double[] { 35.0000, 135.0000, 35.0010, 135.0000 },
                "steps", "Station Stairs", null, null, null, null);
        RoadGraphRouter.RoadWay reverseOnewayPrimary = new RoadGraphRouter.RoadWay(
                new double[] { 35.0010, 135.0000, 35.0000, 135.0000 },
                "primary", "Main Blvd", "yes", null, null, null);
        RoadGraphRouter.RoadWay detourEast = new RoadGraphRouter.RoadWay(
                new double[] { 35.0000, 135.0000, 35.0000, 135.0015 },
                "cycleway", "Side Path E", null, null, null, null);
        RoadGraphRouter.RoadWay detourNorth = new RoadGraphRouter.RoadWay(
                new double[] { 35.0000, 135.0015, 35.0010, 135.0015 },
                "cycleway", "Side Path N", null, null, null, null);
        RoadGraphRouter.RoadWay detourWest = new RoadGraphRouter.RoadWay(
                new double[] { 35.0010, 135.0015, 35.0010, 135.0000 },
                "cycleway", "Side Path W", null, null, null, null);

        assertTrue(RoadGraphRouter.edgeCostFactor(stepsWay, true, false, false) < 0.0);
        assertTrue(RoadGraphRouter.edgeCostFactor(stepsWay, false, false, false) > 0.0);
        assertTrue(RoadGraphRouter.edgeCostFactor(reverseOnewayPrimary, true, false, true) < 0.0);
        assertTrue(RoadGraphRouter.edgeCostFactor(reverseOnewayPrimary, false, false, true) > 0.0);

        List<RoadGraphRouter.RoadWay> ways = Arrays.asList(
                stepsWay, reverseOnewayPrimary, detourEast, detourNorth, detourWest);

        GpxCodec.GpxRoute footRoute = RoadGraphRouter.route(
                ways, 35.0000, 135.0000, 35.0010, 135.0000, "foot", false);
        GpxCodec.GpxRoute bikeRoute = RoadGraphRouter.route(
                ways, 35.0000, 135.0000, 35.0010, 135.0000, "bicycle", false);

        assertNotNull(footRoute);
        assertNotNull(bikeRoute);
        assertTrue("Foot route should take direct shortcut (~111m), got " + footRoute.getTotalDistanceMeters(),
                footRoute.getTotalDistanceMeters() < 150.0);
        assertTrue("Bike route should detour around steps/oneway (>300m), got " + bikeRoute.getTotalDistanceMeters(),
                bikeRoute.getTotalDistanceMeters() > 300.0);
    }

    @Test
    public void route_returnsNullForDisconnectedOrUnreachableRoads() {
        List<RoadGraphRouter.RoadWay> ways = Arrays.asList(
                new RoadGraphRouter.RoadWay(
                        new double[] { 35.0000, 135.0000, 35.0010, 135.0000 },
                        "residential", "West Rd", null, null, null, null),
                new RoadGraphRouter.RoadWay(
                        new double[] { 35.0000, 135.0050, 35.0010, 135.0050 },
                        "residential", "East Rd", null, null, null, null)
        );

        assertNull(RoadGraphRouter.route(ways, 35.0000, 135.0000, 35.0010, 135.0050, "foot", false));
        assertNull(RoadGraphRouter.route(Collections.<RoadGraphRouter.RoadWay>emptyList(),
                35.0000, 135.0000, 35.0010, 135.0000, "foot", false));
        assertNull(RoadGraphRouter.route(ways, 35.0500, 135.0000, 35.0010, 135.0000, "foot", false));
    }

    @Test
    public void edgeCostFactor_handlesAccessAndMotorwayExclusions() {
        RoadGraphRouter.RoadWay motorway = new RoadGraphRouter.RoadWay(
                new double[] { 35.0, 135.0, 35.01, 135.0 },
                "motorway", "Expressway", null, null, null, null);
        RoadGraphRouter.RoadWay privateWithFoot = new RoadGraphRouter.RoadWay(
                new double[] { 35.0, 135.0, 35.01, 135.0 },
                "service", "Gate Path", null, "private", "permissive", "no");

        assertEquals(-1.0, RoadGraphRouter.edgeCostFactor(motorway, false, false, false), 1e-6);
        assertEquals(-1.0, RoadGraphRouter.edgeCostFactor(motorway, true, false, false), 1e-6);
        assertTrue(RoadGraphRouter.edgeCostFactor(privateWithFoot, false, false, false) > 0.0);
        assertEquals(-1.0, RoadGraphRouter.edgeCostFactor(privateWithFoot, true, false, false), 1e-6);
    }

    @Test
    public void crossPrefectureBorderRouting_succeedsWithOverlapBufferAndDeduplicatesSharedWays() {
        // Pref A covers north (Tokyo side) down to buffered border 35.6100;
        // Pref B covers south (Kanagawa side) up to buffered border 35.6450 (~3.9 km overlap).
        // Tamagawa Bridge spans 35.6100..35.6450 inside the shared buffer zone of both files.
        RoadGraphRouter.RoadWay prefANorth = new RoadGraphRouter.RoadWay(
                new double[] { 35.6600, 139.6800, 35.6450, 139.6800 },
                "primary", "Setagaya Dori", null, null, null, null);
        RoadGraphRouter.RoadWay sharedBridgeInA = new RoadGraphRouter.RoadWay(
                new double[] { 35.6450, 139.6800, 35.6275, 139.6800, 35.6100, 139.6800 },
                "primary", "Tamagawa Bridge", null, null, null, null);
        RoadGraphRouter.RoadWay sharedBridgeInB = new RoadGraphRouter.RoadWay(
                new double[] { 35.6450, 139.6800, 35.6275, 139.6800, 35.6100, 139.6800 },
                "primary", "Tamagawa Bridge", null, null, null, null);
        RoadGraphRouter.RoadWay prefBSouth = new RoadGraphRouter.RoadWay(
                new double[] { 35.6100, 139.6800, 35.5900, 139.6800 },
                "primary", "Tsukui Rd", null, null, null, null);

        List<RoadGraphRouter.RoadWay> bufferedTwoMaps = Arrays.asList(
                prefANorth, sharedBridgeInA, sharedBridgeInB, prefBSouth);

        GpxCodec.GpxRoute crossBorder = RoadGraphRouter.route(
                bufferedTwoMaps, 35.6600, 139.6800, 35.5900, 139.6800, "foot", true);
        assertNotNull("Expected buffered cross-border route between neighboring prefectures", crossBorder);
        double directMeters = GeoMath.haversineMeters(35.6600, 139.6800, 35.5900, 139.6800);
        assertEquals(directMeters, crossBorder.getTotalDistanceMeters(), 50.0);

        // Without boundary overlap (Pref A cut at 35.6450, Pref B starting at 35.6100),
        // cross-border route breaks across the unbuffered gap (~3.9 km > MAX_SNAP_DISTANCE_METERS).
        List<RoadGraphRouter.RoadWay> unbufferedSplitMaps = Arrays.asList(prefANorth, prefBSouth);
        assertNull("Unbuffered split at border must fail to bridge neighboring files",
                RoadGraphRouter.route(unbufferedSplitMaps, 35.6600, 139.6800, 35.5900, 139.6800, "foot", true));
    }

    @Test
    public void graphCollapsesShapePointsIntoIntersectionEdgesAndRestoresGeometry() {
        // Two winding road ways (20 shape vertices each, spanning ~1.4 km so middle vertices are
        // outside the 350 m snap box of the start/end) meeting at a single central intersection.
        int[] curvedWestE7 = new int[20 * 2];
        int[] curvedEastE7 = new int[20 * 2];
        for (int i = 0; i < 20; i++) {
            double lat = 35.0000 + i * 0.0004;
            double lonWest = 135.0000 + (i > 0 && i < 19 ? 0.0002 * Math.sin(i * 0.5) : 0.0);
            curvedWestE7[i * 2] = (int) Math.round(lat * 1e7);
            curvedWestE7[i * 2 + 1] = (int) Math.round(lonWest * 1e7);
        }
        for (int i = 0; i < 20; i++) {
            double lat = 35.0076;
            double lon = 135.0000 + i * 0.0005;
            double latJitter = lat + (i > 0 && i < 19 ? 0.0002 * Math.sin(i * 0.5) : 0.0);
            curvedEastE7[i * 2] = (int) Math.round(latJitter * 1e7);
            curvedEastE7[i * 2 + 1] = (int) Math.round(lon * 1e7);
        }

        List<RoadGraphRouter.RoadWay> ways = Arrays.asList(
                new RoadGraphRouter.RoadWay(curvedWestE7, "residential", "Curved West Rd", null, null, null, null),
                new RoadGraphRouter.RoadWay(curvedEastE7, "residential", "Curved East St", null, null, null, null)
        );

        RoadGraphRouter.GraphStats stats = RoadGraphRouter.inspectGraph(
                ways, 35.0000, 135.0000, 35.0076, 135.0095, "foot", false);
        // Only the 3 endpoints/intersection + vertices within 350 m of start/end are nodes,
        // leaving middle shape vertices collapsed (38 unique vertices total).
        assertTrue("Expected intermediate shape vertices to be collapsed, got nodeCount=" + stats.nodeCount,
                stats.nodeCount < 22);

        GpxCodec.GpxRoute route = RoadGraphRouter.route(
                ways, 35.0000, 135.0000, 35.0076, 135.0095, "foot", false);
        assertNotNull(route);
        assertEquals("Restored route must retain all shape vertices", 39, route.getTrackPoints().size());
    }

    @Test
    public void route_fallsBackAcrossIsolatedPrivateIslandToMainNetwork() {
        List<RoadGraphRouter.RoadWay> ways = Arrays.asList(
                new RoadGraphRouter.RoadWay(
                        new double[] { 35.0000, 135.0000, 35.0050, 135.0000 },
                        "residential", "Approach Rd", null, null, null, null),
                new RoadGraphRouter.RoadWay(
                        new double[] { 35.0050, 135.0000, 35.0050, 135.0005 },
                        "residential", "Main Park St", null, null, null, null),
                // Impassable private connector isolating the inner path below.
                new RoadGraphRouter.RoadWay(
                        new double[] { 35.0050, 135.0005, 35.00551, 135.00050 },
                        "footway", "Staff Gate", null, "private", null, null),
                // Isolated 2-node path ~4.4 m from destination (35.00555, 135.00050).
                new RoadGraphRouter.RoadWay(
                        new double[] { 35.00551, 135.00050, 35.00551, 135.00070 },
                        "footway", "Inner Loop", null, null, null, null)
        );

        // Main Park St end (35.0050, 135.0005) is ~61 m away, within MAX_SNAP_DISTANCE_METERS.
        GpxCodec.GpxRoute route = RoadGraphRouter.route(
                ways, 35.0000, 135.0000, 35.00555, 135.00050, "foot", false);
        assertNotNull("Expected fallback from isolated island to reachable main network", route);
        assertTrue("Expected route distance along Main Park St, got " + route.getTotalDistanceMeters(),
                route.getTotalDistanceMeters() > 580.0 && route.getTotalDistanceMeters() < 750.0);
    }

    @Test
    public void route_returnsNullWhenAlreadyCancelled() {
        CountingCancellation cancel = new CountingCancellation(1);
        assertNull(RoadGraphRouter.route(
                longChain(), 35.0000, 135.0000, 35.3000, 135.0000, "foot", false, cancel));
        assertEquals(1, cancel.calls);
    }

    @Test
    public void route_stopsAtTheFirstPollThatReportsCancelled() {
        List<RoadGraphRouter.RoadWay> ways = longChain();
        CountingCancellation never = new CountingCancellation(Integer.MAX_VALUE);
        assertNotNull(RoadGraphRouter.route(
                ways, 35.0000, 135.0000, 35.3000, 135.0000, "foot", false, never));
        // 3000 ways are polled 12 times in each graph pass, the rest comes from A*.
        assertTrue("A* must poll too, got " + never.calls, never.calls > 25);
        for (int k = 1; k <= never.calls; k++) {
            CountingCancellation cancel = new CountingCancellation(k);
            assertNull(RoadGraphRouter.route(
                    ways, 35.0000, 135.0000, 35.3000, 135.0000, "foot", false, cancel));
            assertEquals(k, cancel.calls);
        }
    }

    @Test
    public void route_withoutCancellationMatchesSevenArgumentForm() {
        List<RoadGraphRouter.RoadWay> ways = longChain();
        GpxCodec.GpxRoute plain = RoadGraphRouter.route(
                ways, 35.0000, 135.0000, 35.3000, 135.0000, "foot", false);
        assertNotNull(plain);
        Cancellation[] variants = { null, new CountingCancellation(Integer.MAX_VALUE) };
        for (Cancellation variant : variants) {
            GpxCodec.GpxRoute other = RoadGraphRouter.route(
                    ways, 35.0000, 135.0000, 35.3000, 135.0000, "foot", false, variant);
            assertNotNull(other);
            assertEquals(plain.getTotalDistanceMeters(), other.getTotalDistanceMeters(), 0.0);
            assertEquals(plain.getTurnCues().size(), other.getTurnCues().size());
            assertEquals(plain.getTrackPoints().size(), other.getTrackPoints().size());
            for (int i = 0; i < plain.getTrackPoints().size(); i++) {
                assertArrayEquals(
                        plain.getTrackPoints().get(i), other.getTrackPoints().get(i), 0.0);
            }
        }
    }

    /** 3000 short ways in a straight line, so every joint is a graph node. */
    private static List<RoadGraphRouter.RoadWay> longChain() {
        List<RoadGraphRouter.RoadWay> ways = new ArrayList<RoadGraphRouter.RoadWay>();
        for (int i = 0; i < 3000; i++) {
            ways.add(new RoadGraphRouter.RoadWay(
                    new double[] { 35.0 + i * 0.0001, 135.0, 35.0 + (i + 1) * 0.0001, 135.0 },
                    "residential", "Long Rd", null, null, null, null));
        }
        return ways;
    }

    /** Reports cancelled from the given poll on, and counts the polls. */
    private static final class CountingCancellation implements Cancellation {
        private final int cancelFrom;
        int calls;

        CountingCancellation(int cancelFrom) {
            this.cancelFrom = cancelFrom;
        }

        @Override
        public boolean isCancelled() {
            return ++calls >= cancelFrom;
        }
    }
}
