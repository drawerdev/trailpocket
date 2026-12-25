// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.List;
import java.util.Locale;

/**
 * Pure Java geodesic, distance, bearing, and formatting helpers for offline navigation.
 */
public final class GeoMath {

    /** Mean Earth radius in meters (WGS-84 volumetric approximation). */
    public static final double EARTH_RADIUS_METERS = 6371000.0;

    private static final String[] CARDINALS_EN = {
        "N", "NE", "E", "SE", "S", "SW", "W", "NW"
    };

    private static final String[] CARDINALS_JA = {
        "\u5317", "\u5317\u6771", "\u6771", "\u5357\u6771",
        "\u5357", "\u5357\u897f", "\u897f", "\u5317\u897f"
    };

    private GeoMath() {
    }

    /**
     * Computes the great-circle distance between two WGS-84 coordinates using the Haversine formula.
     *
     * @param lat1 latitude of point 1 in degrees
     * @param lon1 longitude of point 1 in degrees
     * @param lat2 latitude of point 2 in degrees
     * @param lon2 longitude of point 2 in degrees
     * @return distance in meters, or {@code Double.NaN} if any input is non-finite
     */
    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        if (!isFinite(lat1) || !isFinite(lon1) || !isFinite(lat2) || !isFinite(lon2)) {
            return Double.NaN;
        }
        if (lat1 == lat2 && lon1 == lon2) {
            return 0.0;
        }
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dPhi = Math.toRadians(lat2 - lat1);
        double dLambda = Math.toRadians(wrapDeltaLon(lon2 - lon1));

        double sinHalfPhi = Math.sin(dPhi * 0.5);
        double sinHalfLambda = Math.sin(dLambda * 0.5);
        double a = sinHalfPhi * sinHalfPhi
                + Math.cos(phi1) * Math.cos(phi2) * sinHalfLambda * sinHalfLambda;
        if (a < 0.0) {
            a = 0.0;
        } else if (a > 1.0) {
            a = 1.0;
        }
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return EARTH_RADIUS_METERS * c;
    }

    /**
     * Computes the initial forward bearing from point 1 to point 2 in degrees in {@code [0, 360)}.
     *
     * @param lat1 latitude of start point in degrees
     * @param lon1 longitude of start point in degrees
     * @param lat2 latitude of target point in degrees
     * @param lon2 longitude of target point in degrees
     * @return bearing in degrees in {@code [0, 360)}, {@code 0.0} for identical points,
     *         or {@code Double.NaN} if any input is non-finite
     */
    public static double bearingDegrees(double lat1, double lon1, double lat2, double lon2) {
        if (!isFinite(lat1) || !isFinite(lon1) || !isFinite(lat2) || !isFinite(lon2)) {
            return Double.NaN;
        }
        if (lat1 == lat2 && lon1 == lon2) {
            return 0.0;
        }
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLambda = Math.toRadians(wrapDeltaLon(lon2 - lon1));

        double y = Math.sin(dLambda) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLambda);
        double deg = Math.toDegrees(Math.atan2(y, x));
        double normalized = ((deg % 360.0) + 360.0) % 360.0;
        if (normalized >= 360.0 || normalized == -0.0) {
            return 0.0;
        }
        return normalized;
    }

    /**
     * Computes the shortest distance in meters from point P to segment AB using a local
     * equirectangular projection, suitable for short and medium distance off-course checks.
     *
     * @param pLat latitude of point P in degrees
     * @param pLon longitude of point P in degrees
     * @param aLat latitude of segment start A in degrees
     * @param aLon longitude of segment start A in degrees
     * @param bLat latitude of segment end B in degrees
     * @param bLon longitude of segment end B in degrees
     * @return distance in meters, or {@code Double.NaN} if any input is non-finite
     */
    public static double distanceToSegmentMeters(
            double pLat, double pLon,
            double aLat, double aLon,
            double bLat, double bLon) {
        if (!isFinite(pLat) || !isFinite(pLon)
                || !isFinite(aLat) || !isFinite(aLon)
                || !isFinite(bLat) || !isFinite(bLon)) {
            return Double.NaN;
        }
        if (aLat == bLat && aLon == bLon) {
            return haversineMeters(pLat, pLon, aLat, aLon);
        }

        double refLatRad = Math.toRadians((aLat + bLat) * 0.5);
        double metersPerDegLat = Math.toRadians(1.0) * EARTH_RADIUS_METERS;
        double metersPerDegLon = metersPerDegLat * Math.cos(refLatRad);

        double bx = wrapDeltaLon(bLon - aLon) * metersPerDegLon;
        double by = (bLat - aLat) * metersPerDegLat;
        double lenSq = bx * bx + by * by;
        if (lenSq <= 0.0) {
            return haversineMeters(pLat, pLon, aLat, aLon);
        }

        double px = wrapDeltaLon(pLon - aLon) * metersPerDegLon;
        double py = (pLat - aLat) * metersPerDegLat;

        double t = (px * bx + py * by) / lenSq;
        if (t < 0.0) {
            t = 0.0;
        } else if (t > 1.0) {
            t = 1.0;
        }

        double dx = px - t * bx;
        double dy = py - t * by;
        return Math.hypot(dx, dy);
    }

    /**
     * Computes the minimum distance in meters from point P to a polyline of {@code {lat, lon, ...}} arrays.
     *
     * @param pLat    latitude of point P in degrees
     * @param pLon    longitude of point P in degrees
     * @param latLons ordered list of coordinate arrays (at least length 2: {@code {lat, lon}})
     * @return minimum distance in meters, {@code Double.POSITIVE_INFINITY} if the polyline has no valid points,
     *         or {@code Double.NaN} if {@code pLat}/{@code pLon} are non-finite
     */
    public static double distanceToPolylineMeters(double pLat, double pLon, List<double[]> latLons) {
        if (!isFinite(pLat) || !isFinite(pLon)) {
            return Double.NaN;
        }
        if (latLons == null || latLons.isEmpty()) {
            return Double.POSITIVE_INFINITY;
        }

        double minDistance = Double.POSITIVE_INFINITY;
        double prevLat = Double.NaN;
        double prevLon = Double.NaN;
        boolean hasPrev = false;

        for (int i = 0; i < latLons.size(); i++) {
            double[] pt = latLons.get(i);
            if (pt == null || pt.length < 2 || !isFinite(pt[0]) || !isFinite(pt[1])) {
                continue;
            }
            double curLat = pt[0];
            double curLon = pt[1];
            if (!hasPrev) {
                double d = haversineMeters(pLat, pLon, curLat, curLon);
                if (d < minDistance) {
                    minDistance = d;
                }
                prevLat = curLat;
                prevLon = curLon;
                hasPrev = true;
            } else {
                double d = distanceToSegmentMeters(pLat, pLon, prevLat, prevLon, curLat, curLon);
                if (d < minDistance) {
                    minDistance = d;
                }
                prevLat = curLat;
                prevLon = curLon;
            }
        }
        return minDistance;
    }

    public static final String UNIT_AUTO = "auto";
    public static final String UNIT_KM = "km";
    public static final String UNIT_MILES = "mi";
    private static final double METERS_PER_MILE = 1609.344;
    private static final double FEET_PER_METER = 3.28084;

    private static volatile boolean imperial;

    /** Whether distances are shown in miles and feet. */
    public static boolean useMiles(String unit, String country) {
        if (UNIT_MILES.equals(unit)) {
            return true;
        }
        if (UNIT_KM.equals(unit)) {
            return false;
        }
        return "US".equals(country) || "GB".equals(country) || "LR".equals(country);
    }

    public static void setImperial(boolean value) {
        imperial = value;
    }

    public static boolean isImperial() {
        return imperial;
    }

    /** Below 0.1 mile: feet in tens; below 10 miles: one decimal. */
    private static String formatImperial(double meters) {
        double miles = meters / METERS_PER_MILE;
        if (miles < 0.1) {
            return feetInTens(meters) + " ft";
        }
        if (miles >= 9.95) {
            return Math.round(miles) + " mi";
        }
        return String.format(Locale.ROOT, "%.1f mi", miles);
    }

    private static long feetInTens(double meters) {
        return Math.round(meters * FEET_PER_METER / 10.0) * 10L;
    }

    /** As {@link #formatDistance} in miles, with the units spelled out for a voice. */
    public static String formatSpokenDistance(double meters, boolean japanese) {
        double safe = !isFinite(meters) || meters < 0.0 ? 0.0 : meters;
        double miles = safe / METERS_PER_MILE;
        if (miles < 0.1) {
            return feetInTens(safe) + (japanese ? " フィート" : " feet");
        }
        String number = miles >= 9.95 ? Long.toString(Math.round(miles))
                : String.format(Locale.ROOT, "%.1f", miles);
        if (number.endsWith(".0")) {
            number = number.substring(0, number.length() - 2);
        }
        if (japanese) {
            return number + " マイル";
        }
        return number + ("1".equals(number) ? " mile" : " miles");
    }

    /** A height: "38m", or "125 ft" with miles. */
    public static String formatElevation(double meters) {
        return imperial ? feet(meters) + " ft" : Math.round(meters) + "m";
    }

    public static long feet(double meters) {
        return Math.round(meters * FEET_PER_METER);
    }

    /**
     * Formats a distance in meters as a concise human-readable string (e.g. {@code "120 m"}, {@code "1.4 km"}).
     *
     * @param meters   distance in meters
     * @param japanese whether to format for Japanese locale
     * @return formatted distance string
     */
    public static String formatDistance(double meters, boolean japanese) {
        if (imperial) {
            return formatImperial(!isFinite(meters) || meters < 0.0 ? 0.0 : meters);
        }
        if (!isFinite(meters) || meters < 0.0) {
            return "0 m";
        }
        long roundedMeters = Math.round(meters);
        if (roundedMeters < 1000L) {
            return roundedMeters + " m";
        }
        double km = meters / 1000.0;
        if (km >= 10.0) {
            return Math.round(km) + " km";
        }
        return String.format(Locale.ROOT, "%.1f km", km);
    }

    /**
     * Formats a compass bearing in degrees into an 8-point cardinal direction.
     *
     * @param degrees  bearing in degrees
     * @param japanese {@code true} for Japanese cardinals, {@code false} for English abbreviations
     * @return 8-way cardinal string, or {@code ""} if {@code degrees} is non-finite
     */
    public static String formatBearingCardinal(double degrees, boolean japanese) {
        if (!isFinite(degrees)) {
            return "";
        }
        double normalized = ((degrees % 360.0) + 360.0) % 360.0;
        int index = ((int) Math.floor((normalized + 22.5) / 45.0)) % 8;
        return japanese ? CARDINALS_JA[index] : CARDINALS_EN[index];
    }

    /**
     * Normalizes an angle in degrees into {@code [0, 360)}.
     *
     * @param degrees input angle in degrees
     * @return normalized angle in {@code [0, 360)}, or {@code Double.NaN} if non-finite
     */
    public static double normalizeDegrees(double degrees) {
        if (!isFinite(degrees)) {
            return Double.NaN;
        }
        double normalized = ((degrees % 360.0) + 360.0) % 360.0;
        if (normalized >= 360.0 || normalized == -0.0) {
            return 0.0;
        }
        return normalized;
    }

    /** Returns the vertical camera offset that puts a followed position in the lower map area. */
    public static double computeNavCameraShiftPx(int viewHeightPx, int topInsetPx, int bottomInsetPx,
            boolean headingUp) {
        if (viewHeightPx <= 0) {
            return 0.0;
        }
        int safeTop = Math.max(0, Math.min(viewHeightPx / 2, topInsetPx));
        int safeBottom = Math.max(0, Math.min(viewHeightPx - safeTop - 1, bottomInsetPx));
        int visibleH = viewHeightPx - safeTop - safeBottom;
        if (visibleH <= 0) {
            return 0.0;
        }
        return safeTop + visibleH * (headingUp ? 0.72 : 0.50) - viewHeightPx * 0.5;
    }

    /** Converts a screen-down offset into a Mercator pixel movement along the screen-up bearing. */
    public static double[] computeLookAheadPixelDelta(double upBearingDeg, double shiftPx) {
        if (!isFinite(upBearingDeg) || !isFinite(shiftPx) || shiftPx == 0.0) {
            return new double[] { 0.0, 0.0 };
        }
        double rad = Math.toRadians(upBearingDeg);
        return new double[] { shiftPx * Math.sin(rad), -shiftPx * Math.cos(rad) };
    }

    /** Finds the first route point at least 15 metres ahead of the origin, or uses the destination. */
    public static double computeInitialRouteBearingDeg(double originLat, double originLon,
            List<double[]> trackPoints, double fallbackDestLat, double fallbackDestLon) {
        if (!isFinite(originLat) || !isFinite(originLon)) {
            return Double.NaN;
        }
        int nearest = -1;
        double nearestDistance = Double.POSITIVE_INFINITY;
        if (trackPoints != null) {
            for (int i = 0; i < trackPoints.size(); i++) {
                double[] point = trackPoints.get(i);
                if (point == null || point.length < 2 || !isFinite(point[0]) || !isFinite(point[1])) {
                    continue;
                }
                double distance = haversineMeters(originLat, originLon, point[0], point[1]);
                if (distance < nearestDistance) {
                    nearestDistance = distance;
                    nearest = i;
                }
            }
            for (int i = Math.max(0, nearest); i < trackPoints.size(); i++) {
                double[] point = trackPoints.get(i);
                if (point != null && point.length >= 2 && isFinite(point[0]) && isFinite(point[1])
                        && haversineMeters(originLat, originLon, point[0], point[1]) >= 15.0) {
                    return bearingDegrees(originLat, originLon, point[0], point[1]);
                }
            }
        }
        return bearingDegrees(originLat, originLon, fallbackDestLat, fallbackDestLon);
    }

    /**
     * Decides whether a GPS course should win over the compass heading.
     *
     * <p>During navigation a GPS course that has been seen once is kept even when the device
     * stops moving, so the map does not swing to the compass each time the user pauses. Outside
     * navigation only a recent GPS course is used; after {@code nonNavHoldMs} the compass takes
     * over again.</p>
     *
     * @param navActive          whether turn-by-turn navigation is running
     * @param hasGpsBearing      whether a GPS course has been recorded
     * @param gpsBearingElapsedMs monotonic time of that course, 0 or less when unknown
     * @param nowElapsedMs       current monotonic time
     * @param nonNavHoldMs       how long a GPS course stays valid outside navigation
     * @return true when the GPS course should be preferred over the compass
     */
    public static boolean shouldPreferGpsBearing(
            boolean navActive,
            boolean hasGpsBearing,
            long gpsBearingElapsedMs,
            long nowElapsedMs,
            long nonNavHoldMs) {
        if (!hasGpsBearing) {
            return false;
        }
        if (navActive) {
            return true;
        }
        return gpsBearingElapsedMs > 0L && (nowElapsedMs - gpsBearingElapsedMs) < nonNavHoldMs;
    }

    /**
     * Converts a magnetic compass azimuth to a true-north azimuth by adding the magnetic
     * declination for the current place.
     *
     * @param magneticAzimuthDeg magnetic azimuth in degrees
     * @param declinationDeg     magnetic declination in degrees (east positive)
     * @return true azimuth in {@code [0, 360)}, or {@code Double.NaN} if the azimuth is non-finite
     */
    public static double applyMagneticDeclination(double magneticAzimuthDeg, double declinationDeg) {
        if (!isFinite(magneticAzimuthDeg)) {
            return Double.NaN;
        }
        if (!isFinite(declinationDeg)) {
            return normalizeDegrees(magneticAzimuthDeg);
        }
        return normalizeDegrees(magneticAzimuthDeg + declinationDeg);
    }

    /**
     * Computes the shortest signed angular difference from {@code fromDegrees} to {@code toDegrees}
     * in {@code [-180, 180]}.
     *
     * @param fromDegrees starting angle in degrees
     * @param toDegrees   target angle in degrees
     * @return signed delta in degrees, or {@code Double.NaN} if any input is non-finite
     */
    public static double shortestSignedAngleDeltaDeg(double fromDegrees, double toDegrees) {
        if (!isFinite(fromDegrees) || !isFinite(toDegrees)) {
            return Double.NaN;
        }
        double diff = ((toDegrees - fromDegrees) % 360.0 + 540.0) % 360.0 - 180.0;
        return diff == -0.0 ? 0.0 : diff;
    }

    /**
     * Circularly smooths a compass azimuth in degrees across the {@code 0/360} boundary.
     *
     * @param prevDegrees previous smoothed angle in degrees
     * @param nextDegrees newly measured angle in degrees
     * @param alpha       smoothing factor in {@code [0, 1]}
     * @return smoothed angle normalized to {@code [0, 360)}
     */
    public static double smoothAzimuthDegrees(double prevDegrees, double nextDegrees, double alpha) {
        if (!isFinite(nextDegrees)) {
            return normalizeDegrees(prevDegrees);
        }
        if (!isFinite(prevDegrees)) {
            return normalizeDegrees(nextDegrees);
        }
        double clampedAlpha = alpha < 0.0 ? 0.0 : (alpha > 1.0 ? 1.0 : alpha);
        double delta = shortestSignedAngleDeltaDeg(prevDegrees, nextDegrees);
        return normalizeDegrees(prevDegrees + clampedAlpha * delta);
    }

    /**
     * Computes the forward compass azimuth in degrees [0, 360) from a screen-aligned 3x3 rotation matrix.
     * Blends the screen-top axis (+Y, column 1) and back-camera axis (-Z, negated column 2) based on
     * the device tilt (R[8]) so that holding the phone flat (0 deg), angled (45 deg), or upright (90 deg)
     * yields a continuous forward heading without 180-degree flips or threshold jumps.
     *
     * @param r screen-aligned 3x3 rotation matrix in row-major order (length &gt;= 9)
     * @return forward compass azimuth in {@code [0, 360)}, or {@code Double.NaN} if indeterminate
     */
    public static double computeScreenForwardAzimuthDeg(float[] r) {
        if (r == null || r.length < 9) {
            return Double.NaN;
        }
        float zUp = r[8];
        if (Float.isNaN(zUp)) {
            return Double.NaN;
        }
        // Weight for screen-top (+Y): 1.0 when flat (zUp >= 0.70), tapering to 0.0 when vertical/over-tilted (zUp <= -0.15)
        double wY = clamp01((zUp + 0.15) / 0.85);
        // Weight for back-of-phone (-Z): 0.0 when nearly flat (zUp >= 0.80), rising to 1.0 when upright (zUp <= 0.10)
        double wZ = clamp01((0.80 - zUp) / 0.70);

        double forwardEast = r[1] * wY + (-r[2]) * wZ;
        double forwardNorth = r[4] * wY + (-r[5]) * wZ;
        double normSq = forwardEast * forwardEast + forwardNorth * forwardNorth;
        if (normSq < 1e-6 || Double.isNaN(normSq)) {
            return Double.NaN;
        }
        return normalizeDegrees(Math.toDegrees(Math.atan2(forwardEast, forwardNorth)));
    }

    private static double clamp01(double v) {
        if (v < 0.0) {
            return 0.0;
        }
        return v > 1.0 ? 1.0 : v;
    }

    /**
     * Computes a zoom-adaptive radius in density-independent pixels (dp) for the current-location marker.
     * Shrinks modestly at wide overview zooms so it does not obscure labels, and remains compact at close
     * walking/street zoom levels in line with standard mobile map indicators.
     *
     * @param zoomLevel current map zoom level
     * @return marker core radius in dp within {@code [5.5f, 9.5f]}
     */
    public static float locationMarkerRadiusDp(int zoomLevel) {
        if (zoomLevel <= 10) {
            return 5.5f;
        }
        if (zoomLevel >= 19) {
            return 9.5f;
        }
        return 5.5f + ((zoomLevel - 10) / 9.0f) * 4.0f;
    }

    /**
     * Computes the BRouter 5-degree {@code .rd5} routing data filename covering the given
     * coordinate (south-west corner of the 5x5 degree cell, e.g. {@code E135_N35.rd5}).
     *
     * @param lat latitude in degrees
     * @param lon longitude in degrees
     * @return BRouter tile filename, or {@code ""} if coordinates are non-finite
     */
    public static String formatBrouterRd5Filename(double lat, double lon) {
        if (!isFinite(lat) || !isFinite(lon)) {
            return "";
        }
        double clampedLat = Math.max(-90.0, Math.min(89.999999, lat));
        double normLon = wrapDeltaLon(lon);
        if (normLon >= 180.0) {
            normLon = 179.999999;
        }
        int latCell = ((int) Math.floor(clampedLat / 5.0)) * 5;
        int lonCell = ((int) Math.floor(normLon / 5.0)) * 5;
        char lonHemi = lonCell >= 0 ? 'E' : 'W';
        char latHemi = latCell >= 0 ? 'N' : 'S';
        return String.valueOf(lonHemi) + Math.abs(lonCell) + '_' + latHemi + Math.abs(latCell) + ".rd5";
    }

    /**
     * Computes the geographic bounding box {@code {minLat, minLon, maxLat, maxLon}} for a list
     * of {@code {lat, lon, ...}} points, ignoring invalid entries, or returns {@code null} if
     * no valid coordinate exists.
     */
    public static double[] computeBoundingBox(List<double[]> points) {
        if (points == null || points.isEmpty()) {
            return null;
        }
        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;
        boolean found = false;
        for (int i = 0; i < points.size(); i++) {
            double[] pt = points.get(i);
            if (pt == null || pt.length < 2 || !BookmarkItem.isValidCoordinate(pt[0], pt[1])) {
                continue;
            }
            double lat = pt[0];
            double lon = pt[1];
            if (lat < minLat) {
                minLat = lat;
            }
            if (lat > maxLat) {
                maxLat = lat;
            }
            if (lon < minLon) {
                minLon = lon;
            }
            if (lon > maxLon) {
                maxLon = lon;
            }
            found = true;
        }
        if (!found) {
            return null;
        }
        return new double[] { minLat, minLon, maxLat, maxLon };
    }

    private static double wrapDeltaLon(double deltaLon) {
        double d = deltaLon % 360.0;
        if (d > 180.0) {
            d -= 360.0;
        } else if (d < -180.0) {
            d += 360.0;
        }
        return d;
    }

    private static boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }
}
