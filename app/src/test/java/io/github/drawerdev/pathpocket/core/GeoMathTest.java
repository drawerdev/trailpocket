// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link GeoMath}.
 */
public class GeoMathTest {

    @Test
    public void navLookAhead_helpersHandleInsetsDirectionsAndFallback() {
        assertEquals(110.0, GeoMath.computeNavCameraShiftPx(500, 0, 0, true), 0.001);
        assertEquals(78.0, GeoMath.computeNavCameraShiftPx(500, 40, 60, true), 0.001);
        assertEquals(-10.0, GeoMath.computeNavCameraShiftPx(500, 40, 60, false), 0.001);
        assertEquals(0.0, GeoMath.computeNavCameraShiftPx(500, 50, 50, false), 0.001);
        assertEquals(0.0, GeoMath.computeNavCameraShiftPx(0, 0, 0, true), 0.0);
        assertEquals(0.0, GeoMath.computeNavCameraShiftPx(-1, 0, 0, true), 0.0);
        assertEquals(-10.0, GeoMath.computeLookAheadPixelDelta(0, 10)[1], 0.001);
        assertEquals(10.0, GeoMath.computeLookAheadPixelDelta(90, 10)[0], 0.001);
        assertEquals(10.0, GeoMath.computeLookAheadPixelDelta(180, 10)[1], 0.001);
        assertEquals(-10.0, GeoMath.computeLookAheadPixelDelta(270, 10)[0], 0.001);
        assertEquals(0.0, GeoMath.computeLookAheadPixelDelta(Double.NaN, 10)[0], 0.0);
        assertEquals(0.0, GeoMath.computeLookAheadPixelDelta(0, 0)[1], 0.0);
        List<double[]> route = Arrays.asList(new double[] {35.0, 139.0}, new double[] {35.00005, 139.0},
                new double[] {35.001, 139.0});
        assertEquals(0.0, GeoMath.computeInitialRouteBearingDeg(35.0, 139.0, route, 34.0, 138.0), 2.0);
        assertEquals(90.0, GeoMath.computeInitialRouteBearingDeg(35.0, 139.0,
                Collections.<double[]>emptyList(), 35.0, 140.0), 2.0);
        assertTrue(Double.isNaN(GeoMath.computeInitialRouteBearingDeg(Double.NaN, 139.0,
                route, 35.0, 140.0)));
    }

    @Test
    public void haversineMeters_identicalAndKnownPoints() {
        assertEquals(0.0, GeoMath.haversineMeters(35.681236, 139.767125, 35.681236, 139.767125), 1e-6);

        // Tokyo Station to Shinjuku Station (~6.5 - 7.0 km)
        double dist = GeoMath.haversineMeters(35.681236, 139.767125, 35.689592, 139.700413);
        assertTrue("Expected ~6.1 km, got " + dist, dist > 6000.0 && dist < 6300.0);

        // 1 degree of latitude is ~111.195 km
        double oneDegLat = GeoMath.haversineMeters(0.0, 0.0, 1.0, 0.0);
        assertEquals(111194.9, oneDegLat, 50.0);

        // Anti-meridian wrap
        double antimeridian = GeoMath.haversineMeters(0.0, 179.9, 0.0, -179.9);
        assertEquals(GeoMath.haversineMeters(0.0, -0.1, 0.0, 0.1), antimeridian, 1.0);
    }

    @Test
    public void haversineMeters_nonFiniteInputsReturnNaN() {
        assertTrue(Double.isNaN(GeoMath.haversineMeters(Double.NaN, 0.0, 0.0, 0.0)));
        assertTrue(Double.isNaN(GeoMath.haversineMeters(0.0, Double.POSITIVE_INFINITY, 0.0, 0.0)));
    }

    @Test
    public void bearingDegrees_cardinalDirections() {
        assertEquals(0.0, GeoMath.bearingDegrees(35.0, 139.0, 35.0, 139.0), 1e-6);
        assertEquals(0.0, GeoMath.bearingDegrees(35.0, 139.0, 36.0, 139.0), 0.1);
        assertEquals(90.0, GeoMath.bearingDegrees(0.0, 139.0, 0.0, 140.0), 0.1);
        assertEquals(180.0, GeoMath.bearingDegrees(36.0, 139.0, 35.0, 139.0), 0.1);
        assertEquals(270.0, GeoMath.bearingDegrees(0.0, 140.0, 0.0, 139.0), 0.1);
        assertTrue(Double.isNaN(GeoMath.bearingDegrees(Double.NaN, 0.0, 1.0, 1.0)));
    }

    @Test
    public void distanceToSegmentMeters_perpendicularAndEndpoints() {
        // West-East segment along equator from lon 0.0 to 0.01 (~1111.95 m)
        double aLat = 35.0;
        double aLon = 139.0;
        double bLat = 35.0;
        double bLon = 139.01;

        // Point directly north of segment midpoint (~111.2 m north)
        double midLat = 35.001;
        double midLon = 139.005;
        double expectedPerp = GeoMath.haversineMeters(35.0, 139.005, midLat, midLon);
        double actualPerp = GeoMath.distanceToSegmentMeters(midLat, midLon, aLat, aLon, bLat, bLon);
        assertEquals(expectedPerp, actualPerp, 0.5);

        // Point before segment start clamps to endpoint A
        double beforeLat = 35.0;
        double beforeLon = 138.999;
        double expectedA = GeoMath.haversineMeters(beforeLat, beforeLon, aLat, aLon);
        assertEquals(expectedA, GeoMath.distanceToSegmentMeters(beforeLat, beforeLon, aLat, aLon, bLat, bLon), 0.5);

        // Degenerate zero-length segment
        assertEquals(expectedA, GeoMath.distanceToSegmentMeters(beforeLat, beforeLon, aLat, aLon, aLat, aLon), 0.5);
    }

    @Test
    public void distanceToPolylineMeters_handlesEmptySingleAndMultiSegment() {
        assertEquals(Double.POSITIVE_INFINITY,
                GeoMath.distanceToPolylineMeters(35.0, 139.0, null), 0.0);
        assertEquals(Double.POSITIVE_INFINITY,
                GeoMath.distanceToPolylineMeters(35.0, 139.0, Collections.<double[]>emptyList()), 0.0);
        assertTrue(Double.isNaN(GeoMath.distanceToPolylineMeters(Double.NaN, 139.0,
                Collections.singletonList(new double[] { 35.0, 139.0 }))));

        List<double[]> single = Collections.singletonList(new double[] { 35.001, 139.0 });
        assertEquals(GeoMath.haversineMeters(35.0, 139.0, 35.001, 139.0),
                GeoMath.distanceToPolylineMeters(35.0, 139.0, single), 1e-6);

        // L-shaped route: (35.0, 139.0) -> (35.0, 139.01) -> (35.01, 139.01)
        List<double[]> route = Arrays.asList(
                new double[] { 35.0, 139.0 },
                null, // skipped safely
                new double[] { 35.0, 139.01 },
                new double[] { 35.01, 139.01 }
        );
        // Point 55m off the second vertical segment
        double offCourse = GeoMath.distanceToPolylineMeters(35.005, 139.0106, route);
        double expected = GeoMath.haversineMeters(35.005, 139.01, 35.005, 139.0106);
        assertEquals(expected, offCourse, 0.5);
    }

    @Test
    public void formatDistance_metersAndKilometers() {
        assertEquals("0 m", GeoMath.formatDistance(-5.0, false));
        assertEquals("0 m", GeoMath.formatDistance(Double.NaN, true));
        assertEquals("120 m", GeoMath.formatDistance(120.4, false));
        assertEquals("999 m", GeoMath.formatDistance(999.4, true));
        assertEquals("1.0 km", GeoMath.formatDistance(1000.0, false));
        assertEquals("1.4 km", GeoMath.formatDistance(1420.0, true));
        assertEquals("12 km", GeoMath.formatDistance(12400.0, false));
    }

    @Test
    public void formatBearingCardinal_englishAndJapanese() {
        assertEquals("", GeoMath.formatBearingCardinal(Double.NaN, false));
        assertEquals("N", GeoMath.formatBearingCardinal(0.0, false));
        assertEquals("N", GeoMath.formatBearingCardinal(359.0, false));
        assertEquals("NE", GeoMath.formatBearingCardinal(45.0, false));
        assertEquals("E", GeoMath.formatBearingCardinal(90.0, false));
        assertEquals("SE", GeoMath.formatBearingCardinal(135.0, false));
        assertEquals("S", GeoMath.formatBearingCardinal(180.0, false));
        assertEquals("SW", GeoMath.formatBearingCardinal(225.0, false));
        assertEquals("W", GeoMath.formatBearingCardinal(270.0, false));
        assertEquals("NW", GeoMath.formatBearingCardinal(315.0, false));

        assertEquals("\u5317", GeoMath.formatBearingCardinal(10.0, true));
        assertEquals("\u5317\u6771", GeoMath.formatBearingCardinal(45.0, true));
        assertEquals("\u6771", GeoMath.formatBearingCardinal(90.0, true));
        assertEquals("\u5357\u6771", GeoMath.formatBearingCardinal(135.0, true));
        assertEquals("\u5357", GeoMath.formatBearingCardinal(180.0, true));
        assertEquals("\u5357\u897f", GeoMath.formatBearingCardinal(225.0, true));
        assertEquals("\u897f", GeoMath.formatBearingCardinal(270.0, true));
        assertEquals("\u5317\u897f", GeoMath.formatBearingCardinal(-45.0, true));
    }

    @Test
    public void angleHelpers_normalizeDeltaAndCircularSmoothing() {
        assertEquals(0.0, GeoMath.normalizeDegrees(360.0), 1e-6);
        assertEquals(270.0, GeoMath.normalizeDegrees(-90.0), 1e-6);
        assertEquals(15.0, GeoMath.normalizeDegrees(735.0), 1e-6);
        assertTrue(Double.isNaN(GeoMath.normalizeDegrees(Double.NaN)));

        assertEquals(10.0, GeoMath.shortestSignedAngleDeltaDeg(355.0, 5.0), 1e-6);
        assertEquals(-10.0, GeoMath.shortestSignedAngleDeltaDeg(5.0, 355.0), 1e-6);
        assertEquals(90.0, GeoMath.shortestSignedAngleDeltaDeg(0.0, 90.0), 1e-6);
        assertEquals(-90.0, GeoMath.shortestSignedAngleDeltaDeg(90.0, 0.0), 1e-6);

        // Smoothing across 0/360 boundary stays near North instead of flipping through South (180)
        double smoothedNorth = GeoMath.smoothAzimuthDegrees(350.0, 10.0, 0.5);
        assertEquals(0.0, smoothedNorth, 1e-6);

        double smoothedStep = GeoMath.smoothAzimuthDegrees(355.0, 15.0, 0.25);
        assertEquals(0.0, smoothedStep, 1e-6);
    }

    @Test
    public void shouldPreferGpsBearing_holdsDuringNavigationAndExpiresOutside() {
        assertFalse(GeoMath.shouldPreferGpsBearing(false, false, 1000L, 2000L, 4500L));
        assertFalse(GeoMath.shouldPreferGpsBearing(true, false, 1000L, 2000L, 4500L));

        // Navigating: a course seen once stays in use however long the user stands still.
        assertTrue(GeoMath.shouldPreferGpsBearing(true, true, 1000L, 60000L, 4500L));
        assertTrue(GeoMath.shouldPreferGpsBearing(true, true, 1000L, 1000L, 4500L));

        // Outside navigation only a recent course is used.
        assertTrue(GeoMath.shouldPreferGpsBearing(false, true, 1000L, 5499L, 4500L));
        assertFalse(GeoMath.shouldPreferGpsBearing(false, true, 1000L, 5500L, 4500L));
        assertFalse(GeoMath.shouldPreferGpsBearing(false, true, 0L, 1000L, 4500L));
    }

    @Test
    public void applyMagneticDeclination_westEastAndBoundary() {
        assertEquals(352.2, GeoMath.applyMagneticDeclination(0.0, -7.8), 1e-6);
        assertEquals(15.0, GeoMath.applyMagneticDeclination(0.0, 15.0), 1e-6);
        assertEquals(7.2, GeoMath.applyMagneticDeclination(15.0, -7.8), 1e-6);

        // 350 + 15 crosses north to 5; 355 - 5 stays at 350.
        assertEquals(5.0, GeoMath.applyMagneticDeclination(350.0, 15.0), 1e-6);
        assertEquals(350.0, GeoMath.applyMagneticDeclination(355.0, -5.0), 1e-6);
        assertEquals(0.0, GeoMath.applyMagneticDeclination(10.0, -10.0), 1e-6);

        assertTrue(Double.isNaN(GeoMath.applyMagneticDeclination(Double.NaN, 5.0)));
        assertTrue(Double.isNaN(GeoMath.applyMagneticDeclination(Double.POSITIVE_INFINITY, 5.0)));
        assertEquals(90.0, GeoMath.applyMagneticDeclination(90.0, Double.NaN), 1e-6);
    }

    @Test
    public void locationMarkerRadiusDp_scalesMonotonicallyWithZoom() {
        assertEquals(5.5f, GeoMath.locationMarkerRadiusDp(4), 1e-6f);
        assertEquals(5.5f, GeoMath.locationMarkerRadiusDp(10), 1e-6f);
        assertEquals(9.5f, GeoMath.locationMarkerRadiusDp(19), 1e-6f);
        assertEquals(9.5f, GeoMath.locationMarkerRadiusDp(21), 1e-6f);

        float z12 = GeoMath.locationMarkerRadiusDp(12);
        float z15 = GeoMath.locationMarkerRadiusDp(15);
        float z18 = GeoMath.locationMarkerRadiusDp(18);
        assertTrue(z12 > 5.5f && z12 < z15);
        assertTrue(z15 < z18 && z18 < 9.5f);
    }

    @Test
    public void computeBoundingBox_returnsMinMaxAndIgnoresInvalidPoints() {
        assertNull(GeoMath.computeBoundingBox(null));
        assertNull(GeoMath.computeBoundingBox(Collections.<double[]>emptyList()));
        assertNull(GeoMath.computeBoundingBox(Arrays.asList(
                new double[] { Double.NaN, 139.0 },
                new double[] { 95.0, 139.0 }
        )));

        double[] box = GeoMath.computeBoundingBox(Arrays.asList(
                new double[] { 35.68, 139.76 },
                null,
                new double[] { 35.72, 139.70 },
                new double[] { 35.65, 139.81 },
                new double[] { 35.0, 200.0 }
        ));
        assertNotNull(box);
        assertEquals(35.65, box[0], 1e-6);
        assertEquals(139.70, box[1], 1e-6);
        assertEquals(35.72, box[2], 1e-6);
        assertEquals(139.81, box[3], 1e-6);
    }

    @Test
    public void computeScreenForwardAzimuthDeg_continuousAcrossFlatAngledAndUprightTilts() {
        double[] headings = new double[] { 0.0, 90.0, 180.0, 270.0, 37.5 };
        float[] tiltsDeg = new float[] { 0.0f, 45.0f, 90.0f };
        for (int t = 0; t < tiltsDeg.length; t++) {
            double tiltRad = Math.toRadians(tiltsDeg[t]);
            double cosT = Math.cos(tiltRad);
            double sinT = Math.sin(tiltRad);
            for (int h = 0; h < headings.length; h++) {
                double headingDeg = headings[h];
                double yawRad = Math.toRadians(headingDeg);
                double sinY = Math.sin(yawRad);
                double cosY = Math.cos(yawRad);

                // World coords: X=East, Y=North, Z=Up.
                // Tilt pitch about device +X: col1 (+Y top) = (cosT*sinY, cosT*cosY, sinT),
                // col2 (+Z screen normal) = (-sinT*sinY, -sinT*cosY, cosT).
                float[] r = new float[] {
                        (float) cosY, (float) (cosT * sinY), (float) (-sinT * sinY),
                        (float) (-sinY), (float) (cosT * cosY), (float) (-sinT * cosY),
                        0.0f, (float) sinT, (float) cosT
                };
                double actual = GeoMath.computeScreenForwardAzimuthDeg(r);
                double delta = Math.abs(GeoMath.shortestSignedAngleDeltaDeg(headingDeg, actual));
                assertTrue("Expected ~" + headingDeg + " deg at tilt " + tiltsDeg[t] + ", got " + actual,
                        delta < 0.05);
            }
        }
    }

    @Test
    public void computeScreenForwardAzimuthDeg_rejectsInvalidOrDegenerateMatrices() {
        assertTrue(Double.isNaN(GeoMath.computeScreenForwardAzimuthDeg(null)));
        assertTrue(Double.isNaN(GeoMath.computeScreenForwardAzimuthDeg(new float[8])));
        float[] nanMat = new float[] { 1, 0, 0, 0, 1, 0, 0, 0, Float.NaN };
        assertTrue(Double.isNaN(GeoMath.computeScreenForwardAzimuthDeg(nanMat)));
        float[] zeroHoriz = new float[] { 1, 0, 0, 0, 0, 0, 0, 1, 0 };
        assertTrue(Double.isNaN(GeoMath.computeScreenForwardAzimuthDeg(zeroHoriz)));
    }
}
