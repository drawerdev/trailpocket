// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link GpxCodec} and {@link TurnCue}.
 */
public class GpxCodecTest {

    @Test
    public void parseGpx_emptyInputReturnsEmptyRoute() {
        GpxCodec.GpxRoute nullRoute = GpxCodec.parseGpx((String) null);
        assertTrue(nullRoute.getTrackPoints().isEmpty());
        assertTrue(nullRoute.getTurnCues().isEmpty());
        assertEquals(0.0, nullRoute.getTotalDistanceMeters(), 0.0);

        GpxCodec.GpxRoute nullStreamRoute = GpxCodec.parseGpx((InputStream) null);
        assertTrue(nullStreamRoute.getTrackPoints().isEmpty());
        assertTrue(nullStreamRoute.getTurnCues().isEmpty());
        assertEquals(0.0, nullStreamRoute.getTotalDistanceMeters(), 0.0);

        GpxCodec.GpxRoute blankRoute = GpxCodec.parseGpx("   \n\t ");
        assertTrue(blankRoute.getTrackPoints().isEmpty());
        assertTrue(blankRoute.getTurnCues().isEmpty());
        assertEquals(0.0, blankRoute.getTotalDistanceMeters(), 0.0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void parseGpx_malformedXmlThrows() {
        GpxCodec.parseGpx("<gpx><trk><trkseg><trkpt lat=\"35.0\" lon=\"139.0\">");
    }

    @Test
    public void parseGpx_brouterOsmAndStyleTrackAndTurnCues() {
        String gpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<gpx version=\"1.1\" creator=\"BRouter\" "
                + "xmlns=\"http://www.topografix.com/GPX/1/1\" "
                + "xmlns:osmand=\"https://osmand.net\">\n"
                + "  <wpt lat=\"35.6800\" lon=\"139.7600\">\n"
                + "    <name>BL</name>\n"
                + "    <desc>Start on Chuo Dori</desc>\n"
                + "  </wpt>\n"
                + "  <wpt lat=\"35.6810\" lon=\"139.7600\">\n"
                + "    <name>TL</name>\n"
                + "    <desc>Turn left onto Sakura St</desc>\n"
                + "    <extensions><osmand:turn>TL</osmand:turn></extensions>\n"
                + "  </wpt>\n"
                + "  <wpt lat=\"35.6810\" lon=\"139.7620\">\n"
                + "    <name>TR</name>\n"
                + "    <desc>\u53f3\u6298</desc>\n"
                + "    <extensions><osmand:turn>TSLR</osmand:turn><osmand:street>Aoyama Ave</osmand:street></extensions>\n"
                + "  </wpt>\n"
                + "  <wpt lat=\"35.6815\" lon=\"139.7625\">\n"
                + "    <name>Tokyo Cafe</name>\n"
                + "    <desc>Coffee shop</desc>\n"
                + "  </wpt>\n"
                + "  <trk>\n"
                + "    <trkseg>\n"
                + "      <trkpt lat=\"35.6800\" lon=\"139.7600\"><ele>12.5</ele></trkpt>\n"
                + "      <trkpt lat=\"35.6810\" lon=\"139.7600\"></trkpt>\n"
                + "      <trkpt lat=\"35.6810\" lon=\"139.7620\"><ele>15.0</ele></trkpt>\n"
                + "    </trkseg>\n"
                + "  </trk>\n"
                + "</gpx>";

        GpxCodec.GpxRoute route = GpxCodec.parseGpx(gpx);
        List<double[]> pts = route.getTrackPoints();
        assertEquals(3, pts.size());
        assertEquals(12.5, pts.get(0)[2], 1e-6);
        assertTrue(Double.isNaN(pts.get(1)[2]));
        assertEquals(15.0, pts.get(2)[2], 1e-6);

        double d01 = GeoMath.haversineMeters(35.6800, 139.7600, 35.6810, 139.7600);
        double d12 = GeoMath.haversineMeters(35.6810, 139.7600, 35.6810, 139.7620);
        assertEquals(d01 + d12, route.getTotalDistanceMeters(), 0.01);

        // Non-turn POI waypoint "Tokyo Cafe" should not become a turn cue
        List<TurnCue> cues = route.getTurnCues();
        assertEquals(3, cues.size());

        TurnCue startCue = cues.get(0);
        assertEquals(TurnCue.Maneuver.START, startCue.getManeuver());
        assertEquals(0, startCue.getTrackIndex());
        assertEquals(0.0, startCue.getDistanceFromStartMeters(), 1e-6);
        assertEquals("Chuo Dori", startCue.getStreetName());

        TurnCue leftCue = cues.get(1);
        assertEquals(TurnCue.Maneuver.LEFT, leftCue.getManeuver());
        assertEquals(1, leftCue.getTrackIndex());
        assertEquals(d01, leftCue.getDistanceFromStartMeters(), 0.01);
        assertEquals("Turn left onto Sakura St", leftCue.getInstruction());
        assertEquals("Sakura St", leftCue.getStreetName());

        TurnCue slightRightCue = cues.get(2);
        assertEquals(TurnCue.Maneuver.SLIGHT_RIGHT, slightRightCue.getManeuver());
        assertEquals(2, slightRightCue.getTrackIndex());
        assertEquals(d01 + d12, slightRightCue.getDistanceFromStartMeters(), 0.01);
        assertEquals("Aoyama Ave", slightRightCue.getStreetName());
    }

    @Test
    public void parseGpx_routePointsFallbackAndLocusActions() {
        String gpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<gpx version=\"1.1\">\n"
                + "  <rte>\n"
                + "    <rtept lat=\"35.000\" lon=\"139.000\">\n"
                + "      <desc>Continue straight</desc>\n"
                + "    </rtept>\n"
                + "    <rtept lat=\"35.001\" lon=\"139.000\">\n"
                + "      <desc>Roundabout</desc>\n"
                + "      <extensions><locus:rteSimpleAction>27</locus:rteSimpleAction></extensions>\n"
                + "    </rtept>\n"
                + "    <rtept lat=\"35.001\" lon=\"139.001\">\n"
                + "      <desc>\u5230\u7740</desc>\n"
                + "    </rtept>\n"
                + "  </rte>\n"
                + "</gpx>";

        GpxCodec.GpxRoute route = GpxCodec.parseGpx(gpx);
        assertEquals(3, route.getTrackPoints().size());
        assertEquals(3, route.getTurnCues().size());
        assertEquals(TurnCue.Maneuver.STRAIGHT, route.getTurnCues().get(0).getManeuver());
        assertEquals(TurnCue.Maneuver.ROUNDABOUT, route.getTurnCues().get(1).getManeuver());
        assertEquals(TurnCue.Maneuver.ARRIVE, route.getTurnCues().get(2).getManeuver());
        assertTrue(route.getTotalDistanceMeters() > 150.0);
    }

    @Test
    public void parseGpx_japaneseAndSpecialTurnCodes() {
        assertEquals(TurnCue.Maneuver.SHARP_LEFT, GpxCodec.parseTurnCode("TSHL"));
        assertEquals(TurnCue.Maneuver.SHARP_RIGHT, GpxCodec.parseTurnCode("TSHR"));
        assertEquals(TurnCue.Maneuver.SLIGHT_LEFT, GpxCodec.parseTurnCode("KL"));
        assertEquals(TurnCue.Maneuver.UTURN, GpxCodec.parseTurnCode("TU"));
        assertEquals(TurnCue.Maneuver.ROUNDABOUT, GpxCodec.parseTurnCode("RNDB2"));
        assertEquals(TurnCue.Maneuver.LEFT, GpxCodec.parseTurnText("50m\u5148 \u5de6\u6298"));
        assertEquals(TurnCue.Maneuver.UTURN, GpxCodec.parseTurnText("U\u30bf\u30fc\u30f3\u3057\u3066\u304f\u3060\u3055\u3044"));
    }

    @Test
    public void writeGpx_escapesXmlAndRoundTrips() {
        List<double[]> points = Arrays.asList(
                new double[] { 35.681236, 139.767125, 24.5 },
                new double[] { 35.682000, 139.768000, Double.NaN },
                new double[] { 35.683000, 139.769000 }
        );

        String xml = GpxCodec.writeGpx("Walk & Bike <Tokyo> \"1\"", points);
        assertTrue(xml.contains("Walk &amp; Bike &lt;Tokyo&gt; &quot;1&quot;"));
        assertTrue(xml.contains("version=\"1.1\""));

        GpxCodec.GpxRoute parsed = GpxCodec.parseGpx(xml);
        assertEquals(3, parsed.getTrackPoints().size());
        assertEquals(35.681236, parsed.getTrackPoints().get(0)[0], 1e-6);
        assertEquals(139.767125, parsed.getTrackPoints().get(0)[1], 1e-6);
        assertEquals(24.5, parsed.getTrackPoints().get(0)[2], 1e-6);
        assertTrue(Double.isNaN(parsed.getTrackPoints().get(1)[2]));
        assertTrue(Double.isNaN(parsed.getTrackPoints().get(2)[2]));
    }

    @Test
    public void writeGpx_emptyPointsProducesValidEmptyGpx() {
        String xml = GpxCodec.writeGpx("", Collections.<double[]>emptyList());
        GpxCodec.GpxRoute parsed = GpxCodec.parseGpx(xml);
        assertTrue(parsed.getTrackPoints().isEmpty());
    }

    @Test
    public void parseGpx_multipleSegmentsDoNotBridgeGapDistance() {
        String gpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<gpx version=\"1.1\">\n"
                + "  <trk>\n"
                + "    <trkseg>\n"
                + "      <trkpt lat=\"35.0000\" lon=\"139.0000\"/>\n"
                + "      <trkpt lat=\"35.0010\" lon=\"139.0000\"/>\n"
                + "    </trkseg>\n"
                + "    <trkseg>\n"
                + "      <trkpt lat=\"35.1000\" lon=\"139.0000\"/>\n"
                + "      <trkpt lat=\"35.1010\" lon=\"139.0000\"/>\n"
                + "    </trkseg>\n"
                + "  </trk>\n"
                + "</gpx>";
        GpxCodec.GpxRoute route = GpxCodec.parseGpx(gpx);
        assertEquals(2, route.getTrackSegments().size());
        assertEquals(4, route.getTrackPoints().size());
        double expected = GeoMath.haversineMeters(35.0000, 139.0, 35.0010, 139.0)
                + GeoMath.haversineMeters(35.1000, 139.0, 35.1010, 139.0);
        assertEquals(expected, route.getTotalDistanceMeters(), 0.05);
        assertTrue(route.getTotalDistanceMeters() < 500.0);
    }

    @Test
    public void streamingWriteAndParse_preservesUtcTimestamps() throws Exception {
        long utc1 = 1700000000000L; // 2023-11-14T22:13:20Z
        long utc2 = 1700000065000L; // 2023-11-14T22:14:25Z
        List<double[]> points = Arrays.asList(
                new double[] { 35.681236, 139.767125, 24.5, (double) utc1 },
                new double[] { 35.682000, 139.768000, 26.0, (double) utc2 }
        );
        StringWriter writer = new StringWriter();
        GpxCodec.writeGpx("Timestamped Walk", points, writer);
        String xml = writer.toString();
        assertTrue(xml.contains("<time>2023-11-14T22:13:20Z</time>"));
        assertTrue(xml.contains("<time>2023-11-14T22:14:25Z</time>"));

        GpxCodec.GpxRoute parsed = GpxCodec.parseGpx(new ByteArrayInputStream(xml.getBytes("UTF-8")));
        assertEquals(2, parsed.getTrackPoints().size());
        assertEquals(4, parsed.getTrackPoints().get(0).length);
        assertEquals((double) utc1, parsed.getTrackPoints().get(0)[3], 1000.0);
        assertEquals((double) utc2, parsed.getTrackPoints().get(1)[3], 1000.0);
    }

    @Test
    public void parseGpx_skipsOutOfRangeCoordinatesAndBlocksDoctypeEntities() {
        String badCoordsGpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<gpx version=\"1.1\"><trk><trkseg>\n"
                + "  <trkpt lat=\"95.0\" lon=\"139.0\"/>\n"
                + "  <trkpt lat=\"35.0\" lon=\"185.0\"/>\n"
                + "  <trkpt lat=\"35.0\" lon=\"139.0\"/>\n"
                + "</trkseg></trk></gpx>";
        GpxCodec.GpxRoute filtered = GpxCodec.parseGpx(badCoordsGpx);
        assertEquals(1, filtered.getTrackPoints().size());
        assertEquals(35.0, filtered.getTrackPoints().get(0)[0], 1e-6);

        String xxeGpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!DOCTYPE foo [ <!ENTITY secret \"LEAKED_DATA\"> ]>\n"
                + "<gpx version=\"1.1\"><wpt lat=\"35.0\" lon=\"139.0\"><desc>&secret;</desc></wpt>"
                + "<trk><trkseg><trkpt lat=\"35.0\" lon=\"139.0\"/></trkseg></trk></gpx>";
        try {
            GpxCodec.GpxRoute parsed = GpxCodec.parseGpx(xxeGpx);
            if (!parsed.getTurnCues().isEmpty()) {
                assertFalse(parsed.getTurnCues().get(0).getInstruction().contains("LEAKED_DATA"));
            }
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage() != null);
        }
    }

    @Test
    public void parseGpx_loopRouteMapsArriveCueToDestinationTail() {
        String loopGpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<gpx version=\"1.1\" xmlns:osmand=\"https://osmand.net\">\n"
                + "  <wpt lat=\"35.0000\" lon=\"139.0000\"><desc>Turn right</desc><extensions><osmand:turn>TR</osmand:turn></extensions></wpt>\n"
                + "  <wpt lat=\"35.0000\" lon=\"139.0000\"><desc>\u5230\u7740</desc></wpt>\n"
                + "  <trk><trkseg>\n"
                + "    <trkpt lat=\"35.0000\" lon=\"139.0000\"/>\n"
                + "    <trkpt lat=\"35.0010\" lon=\"139.0000\"/>\n"
                + "    <trkpt lat=\"35.0010\" lon=\"139.0010\"/>\n"
                + "    <trkpt lat=\"35.0000\" lon=\"139.0010\"/>\n"
                + "    <trkpt lat=\"35.0000\" lon=\"139.0000\"/>\n"
                + "  </trkseg></trk>\n"
                + "</gpx>";
        GpxCodec.GpxRoute route = GpxCodec.parseGpx(loopGpx);
        assertEquals(2, route.getTurnCues().size());
        assertEquals(0, route.getTurnCues().get(0).getTrackIndex());
        assertEquals(TurnCue.Maneuver.ARRIVE, route.getTurnCues().get(1).getManeuver());
        assertEquals(4, route.getTurnCues().get(1).getTrackIndex());
    }

    @Test
    public void parseGpx_rawTrackSynthesizesTurnsElevationAndReverseRebuildsLeftTurn() {
        // North ~220m, then East ~220m -> Right turn at corner, with climb +15m / descent -5m.
        String rawGpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<gpx version=\"1.1\">\n"
                + "  <trk><trkseg>\n"
                + "    <trkpt lat=\"35.0000\" lon=\"139.0000\"><ele>10</ele><time>2025-01-01T00:00:00Z</time></trkpt>\n"
                + "    <trkpt lat=\"35.0010\" lon=\"139.0000\"><ele>10.5</ele><time>2025-01-01T00:02:00Z</time></trkpt>\n"
                + "    <trkpt lat=\"35.0020\" lon=\"139.0000\"><ele>25</ele><time>2025-01-01T00:04:00Z</time></trkpt>\n"
                + "    <trkpt lat=\"35.0020\" lon=\"139.0012\"><ele>24</ele><time>2025-01-01T00:06:00Z</time></trkpt>\n"
                + "    <trkpt lat=\"35.0020\" lon=\"139.0024\"><ele>20</ele><time>2025-01-01T00:08:00Z</time></trkpt>\n"
                + "  </trkseg></trk>\n"
                + "</gpx>";

        GpxCodec.GpxRoute forward = GpxCodec.parseGpx(rawGpx);
        assertEquals(5, forward.getTrackPoints().size());
        assertTrue(forward.hasElevation());
        assertEquals(10.0, forward.getMinElevationMeters(), 0.1);
        assertEquals(25.0, forward.getMaxElevationMeters(), 0.1);
        assertEquals(15.0, forward.getElevationGainMeters(), 0.1);
        assertEquals(5.0, forward.getElevationLossMeters(), 0.1);
        assertEquals(480000L, forward.getDurationMillis());

        assertTrue(forward.getTurnCues().size() >= 2);
        assertEquals(TurnCue.Maneuver.RIGHT, forward.getTurnCues().get(0).getManeuver());
        assertEquals(TurnCue.Maneuver.ARRIVE,
                forward.getTurnCues().get(forward.getTurnCues().size() - 1).getManeuver());

        GpxCodec.GpxRoute reversed = GpxCodec.reverseRoute(forward);
        assertEquals(5, reversed.getTrackPoints().size());
        assertEquals(35.0020, reversed.getTrackPoints().get(0)[0], 1e-6);
        assertEquals(35.0000, reversed.getTrackPoints().get(4)[0], 1e-6);
        assertEquals(5.0, reversed.getElevationGainMeters(), 0.1);
        assertEquals(15.0, reversed.getElevationLossMeters(), 0.1);
        assertEquals(TurnCue.Maneuver.LEFT, reversed.getTurnCues().get(0).getManeuver());
    }

    @Test
    public void writeAndParseWaypointsGpx_roundTripsBookmarksAndSkipsTurnWpts() throws Exception {
        BookmarkItem bm = new BookmarkItem("bm1", "Base Camp", "Water tap nearby", 35.6812, 139.7671, 1700000000000L);
        StringWriter sw = new StringWriter();
        GpxCodec.writeWaypointsGpx(Collections.singletonList(bm), sw);
        String xml = sw.toString();

        List<BookmarkItem> loaded = GpxCodec.parseWaypoints(xml);
        assertEquals(1, loaded.size());
        assertEquals("Base Camp", loaded.get(0).getName());
        assertEquals("Water tap nearby", loaded.get(0).getNote());
        assertEquals(35.6812, loaded.get(0).getLat(), 1e-5);

        // Turn-hint <wpt> elements containing osmand:turn or TURN: must be ignored as user bookmarks.
        String turnGpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<gpx version=\"1.1\" xmlns:osmand=\"https://osmand.net\">\n"
                + "  <wpt lat=\"35.1\" lon=\"139.1\"><name>TURN:left</name><extensions><osmand:turn>TL</osmand:turn></extensions></wpt>\n"
                + "  <wpt lat=\"35.2\" lon=\"139.2\"><name>Shelter Alpha</name><cmt>Inside gym</cmt></wpt>\n"
                + "</gpx>";
        List<BookmarkItem> wpts = GpxCodec.parseWaypoints(turnGpx);
        assertEquals(1, wpts.size());
        assertEquals("Shelter Alpha", wpts.get(0).getName());
        assertEquals("Inside gym", wpts.get(0).getNote());
    }
}
