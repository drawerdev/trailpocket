// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

/**
 * Pure Java GPX 1.1 parser and writer supporting tracks, routes, and BRouter OsmAnd/Locus turn cues.
 */
public final class GpxCodec {

    /**
     * Immutable parsed GPX route containing track points, segments, turn cues, and total route distance.
     */
    public static final class GpxRoute {
        private final List<double[]> trackPoints;
        private final List<List<double[]>> trackSegments;
        private final List<TurnCue> turnCues;
        private final double totalDistanceMeters;
        private final boolean hasElevation;
        private final double minElevationMeters;
        private final double maxElevationMeters;
        private final double elevationGainMeters;
        private final double elevationLossMeters;
        private final long durationMillis;

        /**
         * Creates a new {@link GpxRoute}.
         *
         * @param trackPoints         list of {@code {lat, lon, ele}} or {@code {lat, lon, ele, utcMs}} arrays
         * @param turnCues            list of mapped {@link TurnCue} instances
         * @param totalDistanceMeters total route length in meters
         */
        public GpxRoute(List<double[]> trackPoints, List<TurnCue> turnCues, double totalDistanceMeters) {
            this(trackPoints, null, turnCues, totalDistanceMeters);
        }

        /**
         * Creates a new {@link GpxRoute} preserving discrete {@code <trkseg>} segments.
         */
        public GpxRoute(List<double[]> trackPoints,
                        List<List<double[]>> trackSegments,
                        List<TurnCue> turnCues,
                        double totalDistanceMeters) {
            if (trackSegments != null && !trackSegments.isEmpty()) {
                List<List<double[]>> segsCopy = new ArrayList<List<double[]>>(trackSegments.size());
                List<double[]> flat = new ArrayList<double[]>();
                for (int s = 0; s < trackSegments.size(); s++) {
                    List<double[]> seg = trackSegments.get(s);
                    if (seg == null || seg.isEmpty()) {
                        continue;
                    }
                    List<double[]> pts = copyPointList(seg);
                    if (!pts.isEmpty()) {
                        segsCopy.add(Collections.unmodifiableList(pts));
                        flat.addAll(pts);
                    }
                }
                this.trackSegments = Collections.unmodifiableList(segsCopy);
                this.trackPoints = Collections.unmodifiableList(flat);
            } else if (trackPoints == null || trackPoints.isEmpty()) {
                this.trackPoints = Collections.emptyList();
                this.trackSegments = Collections.emptyList();
            } else {
                List<double[]> copy = copyPointList(trackPoints);
                this.trackPoints = Collections.unmodifiableList(copy);
                this.trackSegments = copy.isEmpty()
                        ? Collections.<List<double[]>>emptyList()
                        : Collections.singletonList(this.trackPoints);
            }

            if (turnCues == null || turnCues.isEmpty()) {
                this.turnCues = Collections.emptyList();
            } else {
                this.turnCues = Collections.unmodifiableList(new ArrayList<TurnCue>(turnCues));
            }
            this.totalDistanceMeters = totalDistanceMeters;

            double minEle = Double.POSITIVE_INFINITY;
            double maxEle = Double.NEGATIVE_INFINITY;
            double anchorEle = Double.NaN;
            double gain = 0.0;
            double loss = 0.0;
            int trend = 0; // 0=undetermined, +1=climbing, -1=descending
            int eleCount = 0;
            double firstUtc = Double.NaN;
            double lastUtc = Double.NaN;
            final double hysteresisMeters = 2.5;

            for (int i = 0; i < this.trackPoints.size(); i++) {
                double[] pt = this.trackPoints.get(i);
                double ele = pt[2];
                if (!Double.isNaN(ele) && !Double.isInfinite(ele) && ele > -500.0 && ele < 10000.0) {
                    eleCount++;
                    if (ele < minEle) {
                        minEle = ele;
                    }
                    if (ele > maxEle) {
                        maxEle = ele;
                    }
                    if (Double.isNaN(anchorEle)) {
                        anchorEle = ele;
                    } else {
                        double diff = ele - anchorEle;
                        if (trend > 0 && diff > 0.0) {
                            gain += diff;
                            anchorEle = ele;
                        } else if (trend < 0 && diff < 0.0) {
                            loss += -diff;
                            anchorEle = ele;
                        } else if (diff >= hysteresisMeters) {
                            gain += diff;
                            anchorEle = ele;
                            trend = 1;
                        } else if (diff <= -hysteresisMeters) {
                            loss += -diff;
                            anchorEle = ele;
                            trend = -1;
                        }
                    }
                }
                if (pt.length >= 4 && !Double.isNaN(pt[3]) && !Double.isInfinite(pt[3]) && pt[3] > 0.0) {
                    if (Double.isNaN(firstUtc)) {
                        firstUtc = pt[3];
                    }
                    lastUtc = pt[3];
                }
            }

            if (eleCount > 0) {
                this.hasElevation = true;
                this.minElevationMeters = minEle;
                this.maxElevationMeters = maxEle;
                this.elevationGainMeters = gain;
                this.elevationLossMeters = loss;
            } else {
                this.hasElevation = false;
                this.minElevationMeters = Double.NaN;
                this.maxElevationMeters = Double.NaN;
                this.elevationGainMeters = 0.0;
                this.elevationLossMeters = 0.0;
            }
            if (!Double.isNaN(firstUtc) && !Double.isNaN(lastUtc) && lastUtc >= firstUtc) {
                this.durationMillis = Math.round(lastUtc - firstUtc);
            } else {
                this.durationMillis = 0L;
            }
        }

        private static List<double[]> copyPointList(List<double[]> source) {
            List<double[]> copy = new ArrayList<double[]>(source.size());
            for (int i = 0; i < source.size(); i++) {
                double[] pt = source.get(i);
                if (pt != null && pt.length >= 2 && BookmarkItem.isValidCoordinate(pt[0], pt[1])) {
                    double ele = pt.length >= 3 ? pt[2] : Double.NaN;
                    if (pt.length >= 4 && !Double.isNaN(pt[3]) && !Double.isInfinite(pt[3]) && pt[3] > 0.0) {
                        copy.add(new double[] { pt[0], pt[1], ele, pt[3] });
                    } else {
                        copy.add(new double[] { pt[0], pt[1], ele });
                    }
                }
            }
            return copy;
        }

        public List<double[]> getTrackPoints() {
            return trackPoints;
        }

        public List<List<double[]>> getTrackSegments() {
            return trackSegments;
        }

        public List<TurnCue> getTurnCues() {
            return turnCues;
        }

        public double getTotalDistanceMeters() {
            return totalDistanceMeters;
        }

        public boolean hasElevation() {
            return hasElevation;
        }

        public double getMinElevationMeters() {
            return minElevationMeters;
        }

        public double getMaxElevationMeters() {
            return maxElevationMeters;
        }

        public double getElevationGainMeters() {
            return elevationGainMeters;
        }

        public double getElevationLossMeters() {
            return elevationLossMeters;
        }

        public long getDurationMillis() {
            return durationMillis;
        }
    }

    private GpxCodec() {
    }

    /**
     * Parses GPX XML into a {@link GpxRoute}.
     *
     * <p>Parses {@code <trkpt>} points (falling back to {@code <rtept>} if no {@code <trkpt>} exists),
     * extracts BRouter OsmAnd-style and Locus-style turn instructions from {@code <wpt>} and {@code <rtept>},
     * and maps each cue to its nearest track point index and cumulative distance from the start.
     *
     * @param xml GPX XML content; {@code null} or blank returns an empty {@link GpxRoute}
     * @return parsed {@link GpxRoute}
     * @throws IllegalArgumentException if {@code xml} is malformed XML
     */
    public static GpxRoute parseGpx(String xml) {
        if (xml == null || xml.trim().isEmpty()) {
            return new GpxRoute(Collections.<double[]>emptyList(), Collections.<TurnCue>emptyList(), 0.0);
        }
        try {
            return parseGpx(new ByteArrayInputStream(xml.getBytes("UTF-8")));
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read GPX XML", e);
        }
    }

    /**
     * Parses GPX XML from an {@link InputStream} into a {@link GpxRoute} without materializing
     * the entire file into an intermediate String or byte array.
     *
     * @param in GPX XML input stream (not closed by this method); {@code null} or empty stream
     *           returns an empty {@link GpxRoute}
     * @return parsed {@link GpxRoute}
     * @throws IllegalArgumentException if the stream contains malformed GPX XML
     */
    public static GpxRoute parseGpx(InputStream in) {
        if (in == null) {
            return new GpxRoute(Collections.<double[]>emptyList(), Collections.<TurnCue>emptyList(), 0.0);
        }

        GpxSaxHandler handler = new GpxSaxHandler();
        if (!parseWithHandler(in, handler)) {
            return new GpxRoute(Collections.<double[]>emptyList(), Collections.<TurnCue>emptyList(), 0.0);
        }

        List<List<double[]>> segments;
        List<double[]> points;
        if (!handler.trkPoints.isEmpty()) {
            handler.finishCurrentSegment();
            segments = handler.trkSegments;
            points = handler.trkPoints;
        } else if (!handler.rtePoints.isEmpty()) {
            segments = Collections.singletonList(handler.rtePoints);
            points = handler.rtePoints;
        } else {
            segments = Collections.emptyList();
            points = Collections.emptyList();
        }

        double[] cumulative = computeCumulativeDistances(segments, points.size());
        double totalDistance = points.isEmpty() ? 0.0 : cumulative[points.size() - 1];

        List<TurnCue> mappedCues = new ArrayList<TurnCue>(handler.rawCues.size());
        int lastMappedIndex = 0;
        for (int i = 0; i < handler.rawCues.size(); i++) {
            TurnCue raw = handler.rawCues.get(i);
            if (points.isEmpty()) {
                mappedCues.add(raw.withTrackPosition(-1, 0.0));
            } else {
                int nearest;
                if (raw.getManeuver() == TurnCue.Maneuver.ARRIVE && points.size() > 1) {
                    int tailStart = Math.max(lastMappedIndex, points.size() / 2);
                    int tailIdx = findNearestPointIndexFrom(raw.getLat(), raw.getLon(), points, tailStart);
                    double tailDist = GeoMath.haversineMeters(
                            raw.getLat(), raw.getLon(), points.get(tailIdx)[0], points.get(tailIdx)[1]);
                    if (tailDist <= 50.0) {
                        nearest = tailIdx;
                    } else {
                        nearest = findNearestPointIndexSequential(
                                raw.getLat(), raw.getLon(), points, lastMappedIndex);
                    }
                } else {
                    nearest = findNearestPointIndexSequential(
                            raw.getLat(), raw.getLon(), points, lastMappedIndex);
                }
                if (nearest >= lastMappedIndex) {
                    lastMappedIndex = nearest;
                }
                mappedCues.add(raw.withTrackPosition(nearest, cumulative[nearest]));
            }
        }

        Collections.sort(mappedCues, new Comparator<TurnCue>() {
            @Override
            public int compare(TurnCue a, TurnCue b) {
                return Integer.compare(a.getTrackIndex(), b.getTrackIndex());
            }
        });

        if (mappedCues.isEmpty() && points.size() >= 3 && totalDistance >= 40.0) {
            mappedCues = synthesizeTurnCues(segments, points, cumulative);
        }

        return new GpxRoute(points, segments, mappedCues, totalDistance);
    }

    /**
     * Parses non-navigation {@code <wpt>} waypoints from GPX XML into {@link BookmarkItem} records.
     */
    public static List<BookmarkItem> parseWaypoints(String xml) {
        if (xml == null || xml.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            return parseWaypoints(new ByteArrayInputStream(xml.getBytes("UTF-8")));
        } catch (IOException e) {
            throw new IllegalArgumentException("UTF-8 encoding unavailable", e);
        }
    }

    /**
     * Parses non-navigation {@code <wpt>} waypoints from a GPX {@link InputStream}.
     */
    public static List<BookmarkItem> parseWaypoints(InputStream in) {
        if (in == null) {
            return Collections.emptyList();
        }
        GpxSaxHandler handler = new GpxSaxHandler();
        if (!parseWithHandler(in, handler)) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<BookmarkItem>(handler.rawWaypoints));
    }

    /**
     * Serializes a list of {@link BookmarkItem}s as GPX 1.1 {@code <wpt>} waypoints.
     */
    public static String writeWaypointsGpx(List<BookmarkItem> bookmarks) {
        StringWriter sw = new StringWriter(512);
        try {
            writeWaypointsGpx(bookmarks, sw);
        } catch (IOException e) {
            throw new IllegalStateException("StringWriter failed", e);
        }
        return sw.toString();
    }

    /**
     * Streams a list of {@link BookmarkItem}s as GPX 1.1 {@code <wpt>} waypoints.
     */
    public static void writeWaypointsGpx(List<BookmarkItem> bookmarks, Writer out) throws IOException {
        if (out == null) {
            throw new IllegalArgumentException("Writer is null");
        }
        out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        out.write("<gpx version=\"1.1\" creator=\"TrailPocket\" ");
        out.write("xmlns=\"http://www.topografix.com/GPX/1/1\">\n");
        if (bookmarks != null) {
            for (int i = 0; i < bookmarks.size(); i++) {
                BookmarkItem item = bookmarks.get(i);
                if (item == null || !BookmarkItem.isValidCoordinate(item.getLat(), item.getLon())) {
                    continue;
                }
                out.write("  <wpt lat=\"");
                out.write(Double.toString(item.getLat()));
                out.write("\" lon=\"");
                out.write(Double.toString(item.getLon()));
                out.write("\">\n");
                String name = item.getName();
                if (!name.isEmpty()) {
                    out.write("    <name>");
                    out.write(escapeXml(name));
                    out.write("</name>\n");
                }
                String note = item.getNote();
                if (!note.isEmpty()) {
                    out.write("    <desc>");
                    out.write(escapeXml(note));
                    out.write("</desc>\n");
                }
                out.write("  </wpt>\n");
            }
        }
        out.write("</gpx>\n");
        out.flush();
    }

    private static boolean parseWithHandler(InputStream in, GpxSaxHandler handler) {
        try {
            BufferedInputStream bis = in instanceof BufferedInputStream
                    ? (BufferedInputStream) in
                    : new BufferedInputStream(in);
            bis.mark(16);
            int firstByte = bis.read();
            if (firstByte == -1) {
                return false;
            }
            bis.reset();

            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(false);
            disableExternalEntities(factory);
            SAXParser parser = factory.newSAXParser();
            XMLReader reader = parser.getXMLReader();
            reader.setEntityResolver(handler);
            InputSource source = new InputSource(bis);
            source.setEncoding("UTF-8");
            parser.parse(source, handler);
            return true;
        } catch (ParserConfigurationException e) {
            throw new IllegalArgumentException("Failed to configure XML parser", e);
        } catch (SAXException e) {
            throw new IllegalArgumentException("Malformed GPX XML", e);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read GPX XML", e);
        }
    }

    /**
     * Returns a new {@link GpxRoute} with track segments and point order reversed, recomputed distances,
     * and freshly synthesized reverse turn cues.
     */
    public static GpxRoute reverseRoute(GpxRoute route) {
        if (route == null || route.getTrackPoints().isEmpty()) {
            return new GpxRoute(Collections.<double[]>emptyList(), Collections.<TurnCue>emptyList(), 0.0);
        }
        List<List<double[]>> srcSegs = route.getTrackSegments();
        List<List<double[]>> revSegs = new ArrayList<List<double[]>>(srcSegs.size());
        List<double[]> revFlat = new ArrayList<double[]>(route.getTrackPoints().size());
        for (int s = srcSegs.size() - 1; s >= 0; s--) {
            List<double[]> seg = srcSegs.get(s);
            if (seg == null || seg.isEmpty()) {
                continue;
            }
            List<double[]> revSeg = new ArrayList<double[]>(seg.size());
            for (int i = seg.size() - 1; i >= 0; i--) {
                double[] pt = seg.get(i);
                double[] copy = new double[] { pt[0], pt[1], pt.length >= 3 ? pt[2] : Double.NaN };
                revSeg.add(copy);
                revFlat.add(copy);
            }
            revSegs.add(revSeg);
        }
        double[] cumulative = computeCumulativeDistances(revSegs, revFlat.size());
        double totalDistance = revFlat.isEmpty() ? 0.0 : cumulative[revFlat.size() - 1];
        List<TurnCue> revCues = synthesizeTurnCues(revSegs, revFlat, cumulative);
        return new GpxRoute(revFlat, revSegs, revCues, totalDistance);
    }

    /**
     * Synthesizes navigation {@link TurnCue}s from track geometry when a GPX track has no turn hints.
     */
    public static List<TurnCue> synthesizeTurnCues(
            List<List<double[]>> segments,
            List<double[]> points,
            double[] cumulative) {
        if (segments == null || points == null || points.size() < 3
                || cumulative == null || cumulative.length != points.size()) {
            return Collections.emptyList();
        }
        double totalDist = cumulative[points.size() - 1];
        if (totalDist < 40.0) {
            return Collections.emptyList();
        }

        List<TurnCue> synthesized = new ArrayList<TurnCue>();
        int flatOffset = 0;
        double lastCueDist = -100.0;

        for (int s = 0; s < segments.size(); s++) {
            List<double[]> seg = segments.get(s);
            if (seg == null || seg.isEmpty()) {
                continue;
            }
            if (seg.size() >= 3) {
                boolean[] keep = douglasPeuckerIndices(seg, 12.0);
                List<Integer> vertices = new ArrayList<Integer>();
                for (int i = 0; i < seg.size(); i++) {
                    if (keep[i]) {
                        vertices.add(Integer.valueOf(i));
                    }
                }
                for (int v = 1; v < vertices.size() - 1; v++) {
                    int idx = vertices.get(v).intValue();
                    int backIdx = findOffsetIndex(seg, idx, -1, 15.0);
                    int fwdIdx = findOffsetIndex(seg, idx, 1, 15.0);
                    double[] pBack = seg.get(backIdx);
                    double[] pCurr = seg.get(idx);
                    double[] pFwd = seg.get(fwdIdx);
                    double bIn = GeoMath.bearingDegrees(pBack[0], pBack[1], pCurr[0], pCurr[1]);
                    double bOut = GeoMath.bearingDegrees(pCurr[0], pCurr[1], pFwd[0], pFwd[1]);
                    double delta = GeoMath.shortestSignedAngleDeltaDeg(bIn, bOut);
                    TurnCue.Maneuver maneuver = classifyTurnAngle(delta);
                    if (maneuver != null) {
                        int globalIdx = flatOffset + idx;
                        double distFromStart = cumulative[globalIdx];
                        if (distFromStart - lastCueDist >= 20.0 && (totalDist - distFromStart) >= 15.0) {
                            synthesized.add(new TurnCue(
                                    pCurr[0],
                                    pCurr[1],
                                    globalIdx,
                                    maneuver,
                                    "",
                                    "",
                                    distFromStart
                            ));
                            lastCueDist = distFromStart;
                        }
                    }
                }
            }
            flatOffset += seg.size();
        }

        double[] lastPt = points.get(points.size() - 1);
        synthesized.add(new TurnCue(
                lastPt[0],
                lastPt[1],
                points.size() - 1,
                TurnCue.Maneuver.ARRIVE,
                "",
                "",
                totalDist
        ));
        return synthesized;
    }

    private static boolean[] douglasPeuckerIndices(List<double[]> seg, double toleranceMeters) {
        int n = seg.size();
        boolean[] keep = new boolean[n];
        keep[0] = true;
        keep[n - 1] = true;
        if (n <= 2) {
            return keep;
        }
        List<int[]> stack = new ArrayList<int[]>();
        stack.add(new int[] { 0, n - 1 });
        while (!stack.isEmpty()) {
            int[] range = stack.remove(stack.size() - 1);
            int start = range[0];
            int end = range[1];
            if (end - start <= 1) {
                continue;
            }
            double[] a = seg.get(start);
            double[] b = seg.get(end);
            double maxDist = -1.0;
            int maxIdx = -1;
            for (int i = start + 1; i < end; i++) {
                double[] p = seg.get(i);
                double d = GeoMath.distanceToSegmentMeters(p[0], p[1], a[0], a[1], b[0], b[1]);
                if (!Double.isNaN(d) && d > maxDist) {
                    maxDist = d;
                    maxIdx = i;
                }
            }
            if (maxIdx != -1 && maxDist > toleranceMeters) {
                keep[maxIdx] = true;
                stack.add(new int[] { start, maxIdx });
                stack.add(new int[] { maxIdx, end });
            }
        }
        return keep;
    }

    private static int findOffsetIndex(List<double[]> seg, int anchorIdx, int step, double minDistanceMeters) {
        double[] anchor = seg.get(anchorIdx);
        int i = anchorIdx + step;
        int chosen = Math.max(0, Math.min(seg.size() - 1, i));
        while (i >= 0 && i < seg.size()) {
            chosen = i;
            double[] pt = seg.get(i);
            double d = GeoMath.haversineMeters(anchor[0], anchor[1], pt[0], pt[1]);
            if (!Double.isNaN(d) && d >= minDistanceMeters) {
                return chosen;
            }
            i += step;
        }
        return chosen;
    }

    private static TurnCue.Maneuver classifyTurnAngle(double deltaDeg) {
        if (Double.isNaN(deltaDeg)) {
            return null;
        }
        double abs = Math.abs(deltaDeg);
        if (abs < 32.0) {
            return null;
        }
        if (abs >= 162.0) {
            return TurnCue.Maneuver.UTURN;
        }
        if (deltaDeg > 0.0) {
            if (abs < 65.0) {
                return TurnCue.Maneuver.SLIGHT_RIGHT;
            }
            if (abs < 125.0) {
                return TurnCue.Maneuver.RIGHT;
            }
            return TurnCue.Maneuver.SHARP_RIGHT;
        } else {
            if (abs < 65.0) {
                return TurnCue.Maneuver.SLIGHT_LEFT;
            }
            if (abs < 125.0) {
                return TurnCue.Maneuver.LEFT;
            }
            return TurnCue.Maneuver.SHARP_LEFT;
        }
    }

    /**
     * Serializes a track name and list of points as GPX 1.1 XML.
     *
     * @param trackName optional track name (escaped for XML)
     * @param points    list of coordinate arrays ({@code {lat, lon}}, {@code {lat, lon, ele}},
     *                  or {@code {lat, lon, ele, utcMs}})
     * @return valid GPX 1.1 XML string
     */
    public static String writeGpx(String trackName, List<double[]> points) {
        StringWriter sw = new StringWriter(512);
        try {
            writeGpx(trackName, points, sw);
        } catch (IOException e) {
            throw new IllegalStateException("StringWriter failed", e);
        }
        return sw.toString();
    }

    /**
     * Streams GPX 1.1 XML directly into a {@link Writer}.
     *
     * @param trackName optional track name (escaped for XML)
     * @param points    list of coordinate arrays ({@code {lat, lon}}, {@code {lat, lon, ele}},
     *                  or {@code {lat, lon, ele, utcMs}})
     * @param out       destination writer
     * @throws IOException if writing fails
     */
    public static void writeGpx(String trackName, List<double[]> points, Writer out) throws IOException {
        if (out == null) {
            throw new IllegalArgumentException("Writer is null");
        }
        out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        out.write("<gpx version=\"1.1\" creator=\"TrailPocket\" ");
        out.write("xmlns=\"http://www.topografix.com/GPX/1/1\">\n");

        boolean hasName = trackName != null && !trackName.isEmpty();
        if (hasName) {
            out.write("  <metadata>\n");
            out.write("    <name>");
            out.write(escapeXml(trackName));
            out.write("</name>\n");
            out.write("  </metadata>\n");
        }

        out.write("  <trk>\n");
        if (hasName) {
            out.write("    <name>");
            out.write(escapeXml(trackName));
            out.write("</name>\n");
        }
        out.write("    <trkseg>\n");

        if (points != null) {
            SimpleDateFormat isoFmt = null;
            for (int i = 0; i < points.size(); i++) {
                double[] pt = points.get(i);
                if (pt == null || pt.length < 2) {
                    continue;
                }
                double lat = pt[0];
                double lon = pt[1];
                if (!BookmarkItem.isValidCoordinate(lat, lon)) {
                    continue;
                }
                out.write("      <trkpt lat=\"");
                out.write(Double.toString(lat));
                out.write("\" lon=\"");
                out.write(Double.toString(lon));
                out.write("\">");
                if (pt.length >= 3 && !Double.isNaN(pt[2]) && !Double.isInfinite(pt[2])) {
                    out.write("<ele>");
                    out.write(Double.toString(pt[2]));
                    out.write("</ele>");
                }
                if (pt.length >= 4 && !Double.isNaN(pt[3]) && !Double.isInfinite(pt[3]) && pt[3] > 0.0) {
                    if (isoFmt == null) {
                        isoFmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
                        isoFmt.setTimeZone(TimeZone.getTimeZone("UTC"));
                    }
                    out.write("<time>");
                    out.write(isoFmt.format(new Date((long) pt[3])));
                    out.write("</time>");
                }
                out.write("</trkpt>\n");
            }
        }

        out.write("    </trkseg>\n");
        out.write("  </trk>\n");
        out.write("</gpx>\n");
        out.flush();
    }

    private static void disableExternalEntities(SAXParserFactory factory) {
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
        }
        try {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        } catch (Exception ignored) {
        }
        try {
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        } catch (Exception ignored) {
        }
        try {
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        } catch (Exception ignored) {
        }
    }

    private static double[] computeCumulativeDistances(List<List<double[]>> segments, int totalPoints) {
        double[] cumulative = new double[totalPoints];
        int flatIdx = 0;
        double runningTotal = 0.0;
        for (int s = 0; s < segments.size(); s++) {
            List<double[]> seg = segments.get(s);
            if (seg == null || seg.isEmpty()) {
                continue;
            }
            // Start of a new track segment does not bridge distance across the gap.
            cumulative[flatIdx++] = runningTotal;
            for (int i = 1; i < seg.size(); i++) {
                double[] prev = seg.get(i - 1);
                double[] curr = seg.get(i);
                double d = GeoMath.haversineMeters(prev[0], prev[1], curr[0], curr[1]);
                if (!Double.isNaN(d) && !Double.isInfinite(d)) {
                    runningTotal += d;
                }
                cumulative[flatIdx++] = runningTotal;
            }
        }
        return cumulative;
    }

    private static int findNearestPointIndexFrom(double lat, double lon, List<double[]> points, int fromIndex) {
        int start = Math.max(0, Math.min(fromIndex, points.size() - 1));
        int bestIndex = start;
        double bestDist = Double.POSITIVE_INFINITY;
        for (int i = start; i < points.size(); i++) {
            double[] pt = points.get(i);
            double d = GeoMath.haversineMeters(lat, lon, pt[0], pt[1]);
            if (d < bestDist) {
                bestDist = d;
                bestIndex = i;
            }
        }
        return bestIndex;
    }

    private static int findNearestPointIndexSequential(double lat, double lon, List<double[]> points, int fromIndex) {
        int forwardIdx = findNearestPointIndexFrom(lat, lon, points, fromIndex);
        if (fromIndex <= 0) {
            return forwardIdx;
        }
        double[] fPt = points.get(forwardIdx);
        double forwardDist = GeoMath.haversineMeters(lat, lon, fPt[0], fPt[1]);
        if (forwardDist <= 60.0) {
            return forwardIdx;
        }
        int globalIdx = findNearestPointIndexFrom(lat, lon, points, 0);
        double[] gPt = points.get(globalIdx);
        double globalDist = GeoMath.haversineMeters(lat, lon, gPt[0], gPt[1]);
        if (globalDist <= 60.0 && globalDist < forwardDist * 0.5) {
            return globalIdx;
        }
        return forwardIdx;
    }

    private static String escapeXml(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&':
                    out.append("&amp;");
                    break;
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&apos;");
                    break;
                default:
                    out.append(c);
                    break;
            }
        }
        return out.toString();
    }

    private static final class PointBuffer {
        double lat;
        double lon;
        double ele = Double.NaN;
        double timeMs = Double.NaN;
        boolean valid;
        String name;
        String desc;
        String cmt;
        String type;
        String sym;
        String extTurn;
        String extStreet;
        String extLocusAction;
    }

    private static final class GpxSaxHandler extends DefaultHandler {
        final List<double[]> trkPoints = new ArrayList<double[]>();
        final List<List<double[]>> trkSegments = new ArrayList<List<double[]>>();
        final List<double[]> rtePoints = new ArrayList<double[]>();
        final List<TurnCue> rawCues = new ArrayList<TurnCue>();
        final List<BookmarkItem> rawWaypoints = new ArrayList<BookmarkItem>();

        private final StringBuilder textBuffer = new StringBuilder();
        private List<double[]> currentSegment;
        private PointBuffer currentPoint;
        private String currentPointTag;
        private boolean inExtensions;

        @Override
        public InputSource resolveEntity(String publicId, String systemId) {
            return new InputSource(new StringReader(""));
        }

        void finishCurrentSegment() {
            if (currentSegment != null && !currentSegment.isEmpty()) {
                trkSegments.add(currentSegment);
            }
            currentSegment = null;
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attributes) {
            String tag = stripPrefix(localName, qName);
            textBuffer.setLength(0);

            if ("trkseg".equals(tag)) {
                finishCurrentSegment();
                currentSegment = new ArrayList<double[]>();
            } else if ("trkpt".equals(tag) || "rtept".equals(tag) || "wpt".equals(tag)) {
                currentPointTag = tag;
                currentPoint = new PointBuffer();
                inExtensions = false;
                Double lat = parseDoubleOrNull(attributes.getValue("lat"));
                Double lon = parseDoubleOrNull(attributes.getValue("lon"));
                if (lat != null && lon != null
                        && BookmarkItem.isValidCoordinate(lat.doubleValue(), lon.doubleValue())) {
                    currentPoint.lat = lat.doubleValue();
                    currentPoint.lon = lon.doubleValue();
                    currentPoint.valid = true;
                }
            } else if (currentPoint != null && "extensions".equals(tag)) {
                inExtensions = true;
            }
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (currentPoint != null) {
                textBuffer.append(ch, start, length);
            }
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            String tag = stripPrefix(localName, qName);
            if ("trkseg".equals(tag) && currentPoint == null) {
                finishCurrentSegment();
                return;
            }
            if (currentPoint == null) {
                return;
            }
            String value = textBuffer.toString().trim();

            if ("trkpt".equals(tag) || "rtept".equals(tag) || "wpt".equals(tag)) {
                finalizePoint(tag);
                currentPoint = null;
                currentPointTag = null;
                inExtensions = false;
            } else if ("extensions".equals(tag)) {
                inExtensions = false;
            } else if (inExtensions) {
                if ("turn".equals(tag)) {
                    currentPoint.extTurn = value;
                } else if ("street".equals(tag) || "street-name".equals(tag)) {
                    currentPoint.extStreet = value;
                } else if ("rteSimpleAction".equals(tag) || "rtePointAction".equals(tag)) {
                    if (currentPoint.extLocusAction == null || currentPoint.extLocusAction.isEmpty()) {
                        currentPoint.extLocusAction = value;
                    }
                }
            } else {
                if ("ele".equals(tag)) {
                    Double ele = parseDoubleOrNull(value);
                    if (ele != null) {
                        currentPoint.ele = ele.doubleValue();
                    }
                } else if ("time".equals(tag)) {
                    Double t = parseIso8601UtcMillis(value);
                    if (t != null) {
                        currentPoint.timeMs = t.doubleValue();
                    }
                } else if ("name".equals(tag)) {
                    currentPoint.name = value;
                } else if ("desc".equals(tag)) {
                    currentPoint.desc = value;
                } else if ("cmt".equals(tag)) {
                    currentPoint.cmt = value;
                } else if ("type".equals(tag)) {
                    currentPoint.type = value;
                } else if ("sym".equals(tag)) {
                    currentPoint.sym = value;
                }
            }
            textBuffer.setLength(0);
        }

        private void finalizePoint(String tag) {
            if (!currentPoint.valid) {
                return;
            }
            if ("trkpt".equals(tag)) {
                double[] pt;
                if (!Double.isNaN(currentPoint.timeMs) && currentPoint.timeMs > 0.0) {
                    pt = new double[] {
                            currentPoint.lat, currentPoint.lon, currentPoint.ele, currentPoint.timeMs
                    };
                } else {
                    pt = new double[] { currentPoint.lat, currentPoint.lon, currentPoint.ele };
                }
                trkPoints.add(pt);
                if (currentSegment == null) {
                    currentSegment = new ArrayList<double[]>();
                }
                currentSegment.add(pt);
                return;
            }
            if ("rtept".equals(tag)) {
                rtePoints.add(new double[] { currentPoint.lat, currentPoint.lon, currentPoint.ele });
            } else if ("wpt".equals(tag) && !isPureTurnCueWaypoint(currentPoint)) {
                String wptName = currentPoint.name != null ? currentPoint.name.trim() : "";
                if (wptName.isEmpty()) {
                    wptName = String.format(Locale.US, "%.5f, %.5f", currentPoint.lat, currentPoint.lon);
                }
                String wptNote = firstNonEmpty(currentPoint.desc, currentPoint.cmt, "");
                long ts = (!Double.isNaN(currentPoint.timeMs) && currentPoint.timeMs > 0.0)
                        ? (long) currentPoint.timeMs
                        : 0L;
                rawWaypoints.add(new BookmarkItem(
                        "wpt_" + rawWaypoints.size(),
                        wptName,
                        wptNote,
                        currentPoint.lat,
                        currentPoint.lon,
                        ts
                ));
            }

            TurnCue cue = buildTurnCue(currentPoint);
            if (cue != null) {
                rawCues.add(cue);
            }
        }
    }

    private static boolean isPureTurnCueWaypoint(PointBuffer pt) {
        if (pt.extTurn != null && !pt.extTurn.isEmpty()) {
            return true;
        }
        if (pt.extLocusAction != null && !pt.extLocusAction.isEmpty()) {
            return true;
        }
        if (parseTurnCode(pt.type) != null) {
            return true;
        }
        if (pt.name != null && !pt.name.contains(" ") && parseTurnCode(pt.name) != null) {
            return true;
        }
        return false;
    }

    private static TurnCue buildTurnCue(PointBuffer pt) {
        TurnCue.Maneuver maneuver = detectManeuver(pt);
        if (maneuver == null) {
            return null;
        }

        String instruction = firstNonEmpty(pt.desc, pt.cmt, pt.name);
        if (instruction.isEmpty()) {
            instruction = maneuver.name();
        }

        String streetName = "";
        if (pt.extStreet != null && !pt.extStreet.isEmpty()) {
            streetName = pt.extStreet;
        } else {
            streetName = extractStreetFromInstruction(instruction);
            if (streetName.isEmpty()
                    && pt.name != null
                    && !pt.name.isEmpty()
                    && !pt.name.equals(instruction)
                    && parseTurnCode(pt.name) == null) {
                streetName = pt.name;
            }
        }

        return new TurnCue(pt.lat, pt.lon, -1, maneuver, instruction, streetName, 0.0);
    }

    private static TurnCue.Maneuver detectManeuver(PointBuffer pt) {
        TurnCue.Maneuver m = parseTurnCode(pt.extTurn);
        if (m != null) {
            return m;
        }
        m = parseLocusAction(pt.extLocusAction);
        if (m != null) {
            return m;
        }
        m = parseTurnCode(pt.type);
        if (m != null) {
            return m;
        }
        m = parseTurnCode(pt.name);
        if (m != null) {
            return m;
        }
        m = parseTurnText(pt.desc);
        if (m != null) {
            return m;
        }
        m = parseTurnText(pt.cmt);
        if (m != null) {
            return m;
        }
        m = parseTurnText(pt.name);
        if (m != null) {
            return m;
        }
        m = parseTurnText(pt.sym);
        if (m != null) {
            return m;
        }
        return parseTurnText(pt.type);
    }

    static TurnCue.Maneuver parseTurnCode(String raw) {
        if (raw == null) {
            return null;
        }
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (code.isEmpty()) {
            return null;
        }
        if ("C".equals(code) || "CONT".equals(code) || "CONTINUE".equals(code)) {
            return TurnCue.Maneuver.STRAIGHT;
        }
        if ("TL".equals(code)) {
            return TurnCue.Maneuver.LEFT;
        }
        if ("TSLL".equals(code) || "KL".equals(code) || "KEEP_LEFT".equals(code) || "SLIGHT_LEFT".equals(code)) {
            return TurnCue.Maneuver.SLIGHT_LEFT;
        }
        if ("TSHL".equals(code) || "SHARP_LEFT".equals(code)) {
            return TurnCue.Maneuver.SHARP_LEFT;
        }
        if ("TR".equals(code)) {
            return TurnCue.Maneuver.RIGHT;
        }
        if ("TSLR".equals(code) || "KR".equals(code) || "KEEP_RIGHT".equals(code) || "SLIGHT_RIGHT".equals(code)) {
            return TurnCue.Maneuver.SLIGHT_RIGHT;
        }
        if ("TSHR".equals(code) || "SHARP_RIGHT".equals(code)) {
            return TurnCue.Maneuver.SHARP_RIGHT;
        }
        if ("TU".equals(code) || "TRU".equals(code) || "UTURN".equals(code)) {
            return TurnCue.Maneuver.UTURN;
        }
        if (code.startsWith("RNDB") || code.startsWith("RNLB") || code.startsWith("EXIT")
                || "ROUNDABOUT".equals(code)) {
            return TurnCue.Maneuver.ROUNDABOUT;
        }
        if ("BL".equals(code) || "START".equals(code)) {
            return TurnCue.Maneuver.START;
        }
        if ("EL".equals(code) || "END".equals(code) || "FINISH".equals(code) || "ARRIVE".equals(code)) {
            return TurnCue.Maneuver.ARRIVE;
        }
        return null;
    }

    private static TurnCue.Maneuver parseLocusAction(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            int code = Integer.parseInt(trimmed);
            switch (code) {
                case 1:
                case 11:
                case 19:
                    return TurnCue.Maneuver.STRAIGHT;
                case 3:
                case 9:
                case 16:
                case 18:
                case 21:
                    return TurnCue.Maneuver.SLIGHT_LEFT;
                case 4:
                    return TurnCue.Maneuver.LEFT;
                case 5:
                    return TurnCue.Maneuver.SHARP_LEFT;
                case 6:
                case 10:
                case 15:
                case 17:
                case 20:
                    return TurnCue.Maneuver.SLIGHT_RIGHT;
                case 7:
                    return TurnCue.Maneuver.RIGHT;
                case 8:
                    return TurnCue.Maneuver.SHARP_RIGHT;
                case 12:
                case 13:
                case 14:
                    return TurnCue.Maneuver.UTURN;
                case 24:
                case 25:
                case 26:
                    return TurnCue.Maneuver.ARRIVE;
                default:
                    if (code >= 27 && code <= 34) {
                        return TurnCue.Maneuver.ROUNDABOUT;
                    }
                    return null;
            }
        } catch (NumberFormatException ignored) {
            return parseTurnCode(trimmed);
        }
    }

    static TurnCue.Maneuver parseTurnText(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);

        // U-turn and roundabout first so phrases like "make a left u-turn" match UTURN
        if (lower.contains("u-turn") || lower.contains("uturn") || lower.contains("u turn")
                || lower.contains("u\u30bf\u30fc\u30f3") || lower.contains("\u30e6\u30fc\u30bf\u30fc\u30f3")
                || lower.contains("\u8ee2\u56de")) {
            return TurnCue.Maneuver.UTURN;
        }
        if (lower.contains("roundabout") || lower.contains("rotary")
                || lower.contains("\u30ed\u30fc\u30bf\u30ea\u30fc")
                || lower.contains("\u74b0\u72b6\u4ea4\u5dee\u70b9")
                || lower.contains("\u30e9\u30a6\u30f3\u30c9\u30a2\u30d0\u30a6\u30c8")) {
            return TurnCue.Maneuver.ROUNDABOUT;
        }

        // Sharp / slight variants before plain left/right
        if (lower.contains("sharp left") || lower.contains("hard left")
                || lower.contains("\u92ed\u89d2\u306b\u5de6") || lower.contains("\u5927\u304d\u304f\u5de6")) {
            return TurnCue.Maneuver.SHARP_LEFT;
        }
        if (lower.contains("slight left") || lower.contains("bear left")
                || lower.contains("keep left") || lower.contains("half left")
                || lower.contains("\u3084\u3084\u5de6") || lower.contains("\u5de6\u659c\u3081")
                || lower.contains("\u5de6\u65b9\u5411")) {
            return TurnCue.Maneuver.SLIGHT_LEFT;
        }
        if (lower.contains("sharp right") || lower.contains("hard right")
                || lower.contains("\u92ed\u89d2\u306b\u53f3") || lower.contains("\u5927\u304d\u304f\u53f3")) {
            return TurnCue.Maneuver.SHARP_RIGHT;
        }
        if (lower.contains("slight right") || lower.contains("bear right")
                || lower.contains("keep right") || lower.contains("half right")
                || lower.contains("\u3084\u3084\u53f3") || lower.contains("\u53f3\u659c\u3081")
                || lower.contains("\u53f3\u65b9\u5411")) {
            return TurnCue.Maneuver.SLIGHT_RIGHT;
        }

        if (lower.contains("turn left") || containsWord(lower, "left")
                || lower.contains("\u5de6\u6298") || lower.contains("\u5de6\u306b")
                || lower.contains("\u5de6\u3078")) {
            return TurnCue.Maneuver.LEFT;
        }
        if (lower.contains("turn right") || containsWord(lower, "right")
                || lower.contains("\u53f3\u6298") || lower.contains("\u53f3\u306b")
                || lower.contains("\u53f3\u3078")) {
            return TurnCue.Maneuver.RIGHT;
        }

        if (containsWord(lower, "straight") || containsWord(lower, "continue") || containsWord(lower, "head")
                || lower.contains("\u76f4\u9032") || lower.contains("\u307e\u3063\u3059\u3050")) {
            return TurnCue.Maneuver.STRAIGHT;
        }
        if (containsWord(lower, "arrive") || containsWord(lower, "destination") || containsWord(lower, "finish")
                || lower.contains("\u5230\u7740") || lower.contains("\u76ee\u7684\u5730")) {
            return TurnCue.Maneuver.ARRIVE;
        }
        if (containsWord(lower, "start") || containsWord(lower, "depart")
                || lower.contains("\u51fa\u767a") || lower.contains("\u958b\u59cb")) {
            return TurnCue.Maneuver.START;
        }

        return null;
    }

    private static boolean containsWord(String text, String word) {
        int idx = 0;
        int wordLen = word.length();
        while ((idx = text.indexOf(word, idx)) >= 0) {
            boolean leftOk = (idx == 0) || !Character.isLetterOrDigit(text.charAt(idx - 1));
            int end = idx + wordLen;
            boolean rightOk = (end == text.length()) || !Character.isLetterOrDigit(text.charAt(end));
            if (leftOk && rightOk) {
                return true;
            }
            idx += wordLen;
        }
        return false;
    }

    private static String extractStreetFromInstruction(String instruction) {
        String lower = instruction.toLowerCase(Locale.ROOT);
        String[] markers = { " onto ", " into ", " on " };
        for (int i = 0; i < markers.length; i++) {
            int idx = lower.indexOf(markers[i]);
            if (idx >= 0) {
                String tail = instruction.substring(idx + markers[i].length()).trim();
                if (!tail.isEmpty()) {
                    return tail;
                }
            }
        }
        return "";
    }

    private static String firstNonEmpty(String a, String b, String c) {
        if (a != null && !a.isEmpty()) {
            return a;
        }
        if (b != null && !b.isEmpty()) {
            return b;
        }
        if (c != null && !c.isEmpty()) {
            return c;
        }
        return "";
    }

    private static String stripPrefix(String localName, String qName) {
        if (localName != null && !localName.isEmpty()) {
            return localName;
        }
        if (qName == null) {
            return "";
        }
        int colon = qName.indexOf(':');
        return colon >= 0 ? qName.substring(colon + 1) : qName;
    }

    private static Double parseDoubleOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            double d = Double.parseDouble(trimmed);
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                return null;
            }
            return Double.valueOf(d);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static Double parseIso8601UtcMillis(String value) {
        if (value == null) {
            return null;
        }
        String s = value.trim();
        if (s.length() < 19 || s.charAt(10) != 'T') {
            return null;
        }
        try {
            String base = s.substring(0, 19);
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            fmt.setLenient(false);
            fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date parsed = fmt.parse(base);
            if (parsed == null) {
                return null;
            }
            long ms = parsed.getTime();
            int pos = 19;
            if (pos < s.length() && s.charAt(pos) == '.') {
                pos++;
                int fracDigits = 0;
                int fracMs = 0;
                int weight = 100;
                while (pos < s.length()) {
                    char c = s.charAt(pos);
                    if (c < '0' || c > '9') {
                        break;
                    }
                    if (fracDigits < 3) {
                        fracMs += (c - '0') * weight;
                        weight /= 10;
                    }
                    fracDigits++;
                    pos++;
                }
                ms += fracMs;
            }
            if (pos < s.length()) {
                char tz = s.charAt(pos);
                if (tz == 'Z' || tz == 'z') {
                    // Already UTC.
                } else if (tz == '+' || tz == '-') {
                    int sign = tz == '+' ? 1 : -1;
                    String offsetStr = s.substring(pos + 1).replace(":", "");
                    if (offsetStr.length() >= 4) {
                        int hh = Integer.parseInt(offsetStr.substring(0, 2));
                        int mm = Integer.parseInt(offsetStr.substring(2, 4));
                        long offsetMs = (hh * 60L + mm) * 60000L;
                        ms -= sign * offsetMs;
                    }
                }
            }
            return Double.valueOf((double) ms);
        } catch (ParseException ignored) {
            return null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
