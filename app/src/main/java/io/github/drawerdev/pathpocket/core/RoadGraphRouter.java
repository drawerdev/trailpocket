// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure Java offline A* road-graph router operating on polyline ways extracted from vector maps.
 * Supports pedestrian ({@code foot}) and cycling ({@code bicycle}) profiles with one-way,
 * access, and highway weighting rules, producing a {@link GpxCodec.GpxRoute} with {@link TurnCue}s.
 */
public final class RoadGraphRouter {

    private static final double MAX_SNAP_DISTANCE_METERS = 350.0;
    private static final double HEURISTIC_MIN_FACTOR = 0.80;

    /**
     * Immutable road polyline with OSM routing tags.
     */
    public static final class RoadWay {
        public final double[] latLonPairs;
        public final String highway;
        public final String name;
        public final String oneway;
        public final String access;
        public final String foot;
        public final String bicycle;

        public RoadWay(
                double[] latLonPairs,
                String highway,
                String name,
                String oneway,
                String access,
                String foot,
                String bicycle) {
            this.latLonPairs = latLonPairs;
            this.highway = highway;
            this.name = name != null ? name : "";
            this.oneway = oneway;
            this.access = access;
            this.foot = foot;
            this.bicycle = bicycle;
        }
    }

    private static final class Edge {
        final int to;
        final double cost;
        final String streetName;

        Edge(int to, double cost, String streetName) {
            this.to = to;
            this.cost = cost;
            this.streetName = streetName;
        }
    }

    private static final class MinHeap {
        private int[] nodes = new int[256];
        private double[] fScores = new double[256];
        private int size;

        void push(int node, double f) {
            if (size == nodes.length) {
                int newCap = nodes.length * 2;
                int[] nextNodes = new int[newCap];
                double[] nextF = new double[newCap];
                System.arraycopy(nodes, 0, nextNodes, 0, size);
                System.arraycopy(fScores, 0, nextF, 0, size);
                nodes = nextNodes;
                fScores = nextF;
            }
            int idx = size++;
            while (idx > 0) {
                int parent = (idx - 1) >>> 1;
                if (fScores[parent] <= f) {
                    break;
                }
                nodes[idx] = nodes[parent];
                fScores[idx] = fScores[parent];
                idx = parent;
            }
            nodes[idx] = node;
            fScores[idx] = f;
        }

        boolean isEmpty() {
            return size == 0;
        }

        int popNode() {
            int top = nodes[0];
            int lastIdx = --size;
            if (lastIdx > 0) {
                int lastNode = nodes[lastIdx];
                double lastF = fScores[lastIdx];
                int idx = 0;
                int half = size >>> 1;
                while (idx < half) {
                    int child = (idx << 1) + 1;
                    int right = child + 1;
                    if (right < size && fScores[right] < fScores[child]) {
                        child = right;
                    }
                    if (lastF <= fScores[child]) {
                        break;
                    }
                    nodes[idx] = nodes[child];
                    fScores[idx] = fScores[child];
                    idx = child;
                }
                nodes[idx] = lastNode;
                fScores[idx] = lastF;
            }
            return top;
        }
    }

    private RoadGraphRouter() {
    }

    /**
     * Evaluates the traversal cost multiplier for a road way in the given direction,
     * or returns {@code -1.0} if traversal is prohibited.
     *
     * @param way        road polyline metadata
     * @param bike       {@code true} for bicycle routing, {@code false} for pedestrian
     * @param fast       {@code true} to prefer faster arterial roads over quiet/scenic paths
     * @param reverseDir {@code true} when traversing opposite to the way's vertex order
     * @return positive cost multiplier, or {@code -1.0} when impassable
     */
    public static double edgeCostFactor(RoadWay way, boolean bike, boolean fast, boolean reverseDir) {
        if (way == null) {
            return -1.0;
        }
        String hw = normalizeTag(way.highway);
        if (hw.isEmpty()) {
            return -1.0;
        }
        if ("proposed".equals(hw) || "construction".equals(hw) || "abandoned".equals(hw)
                || "razed".equals(hw) || "platform".equals(hw) || "rest_area".equals(hw)
                || "services".equals(hw) || "bus_guideway".equals(hw) || "raceway".equals(hw)
                || "bridleway".equals(hw) || "corridor".equals(hw) || "elevator".equals(hw)
                || "motorway".equals(hw) || "motorway_link".equals(hw)
                || "trunk".equals(hw) || "trunk_link".equals(hw)) {
            return -1.0;
        }

        String acc = normalizeTag(way.access);
        String ft = normalizeTag(way.foot);
        String bic = normalizeTag(way.bicycle);

        if ("private".equals(acc) || "no".equals(acc)) {
            if (bike) {
                if (!isExplicitlyAllowed(bic)) {
                    return -1.0;
                }
            } else {
                if (!isExplicitlyAllowed(ft)) {
                    return -1.0;
                }
            }
        }

        if (!bike && ("no".equals(ft) || "private".equals(ft))) {
            return -1.0;
        }
        if (bike && ("no".equals(bic) || "private".equals(bic) || "steps".equals(hw))) {
            return -1.0;
        }

        double onewayPenalty = 1.0;
        if (bike) {
            String ow = normalizeTag(way.oneway);
            boolean forwardOneway = "yes".equals(ow) || "1".equals(ow) || "true".equals(ow);
            boolean reverseOneway = "-1".equals(ow);
            boolean againstOneway = (forwardOneway && reverseDir) || (reverseOneway && !reverseDir);
            if (againstOneway && !"use_sidepath".equals(bic) && !"yes".equals(bic)) {
                if ("primary".equals(hw) || "primary_link".equals(hw)
                        || "secondary".equals(hw) || "secondary_link".equals(hw)
                        || "tertiary".equals(hw) || "tertiary_link".equals(hw)) {
                    return -1.0;
                }
                onewayPenalty = 3.2;
            }
        }

        double base;
        if (!bike) {
            if ("footway".equals(hw) || "pedestrian".equals(hw) || "path".equals(hw)
                    || "living_street".equals(hw) || "residential".equals(hw) || "service".equals(hw)
                    || "unclassified".equals(hw) || "cycleway".equals(hw)) {
                base = 1.0;
            } else if ("tertiary".equals(hw) || "tertiary_link".equals(hw)) {
                base = 1.05;
            } else if ("secondary".equals(hw) || "secondary_link".equals(hw)
                    || "primary".equals(hw) || "primary_link".equals(hw)) {
                base = fast ? 1.05 : 1.20;
            } else if ("steps".equals(hw)) {
                base = 1.30;
            } else if ("track".equals(hw)) {
                base = 1.25;
            } else {
                base = 1.15;
            }
        } else {
            if ("cycleway".equals(hw)) {
                base = 0.85;
            } else if ("residential".equals(hw) || "living_street".equals(hw)
                    || "unclassified".equals(hw) || "tertiary".equals(hw)
                    || "tertiary_link".equals(hw) || "service".equals(hw)) {
                base = 1.0;
            } else if ("secondary".equals(hw) || "secondary_link".equals(hw)
                    || "primary".equals(hw) || "primary_link".equals(hw)) {
                base = fast ? 1.0 : 1.25;
            } else if ("footway".equals(hw) || "pedestrian".equals(hw)
                    || "path".equals(hw) || "track".equals(hw)) {
                base = 1.45;
            } else {
                base = 1.25;
            }
        }
        return base * onewayPenalty;
    }

    /**
     * Searches a lowest-cost route along {@code ways} from {@code (startLat, startLon)} to
     * {@code (endLat, endLon)} using A*.
     *
     * @return a {@link GpxCodec.GpxRoute} with track points and synthesized turn cues, or {@code null}
     *         if no connected road route exists within the snap limit
     */
    public static GpxCodec.GpxRoute route(
            List<RoadWay> ways,
            double startLat,
            double startLon,
            double endLat,
            double endLon,
            String vehicleMode,
            boolean fast) {
        if (ways == null || ways.isEmpty()
                || !BookmarkItem.isValidCoordinate(startLat, startLon)
                || !BookmarkItem.isValidCoordinate(endLat, endLon)) {
            return null;
        }

        boolean bike = "bicycle".equals(vehicleMode);

        Map<Long, Integer> keyToIndex = new HashMap<Long, Integer>();
        List<double[]> nodeCoords = new ArrayList<double[]>();
        List<List<Edge>> adj = new ArrayList<List<Edge>>();

        for (int w = 0; w < ways.size(); w++) {
            RoadWay way = ways.get(w);
            if (way == null || way.latLonPairs == null || way.latLonPairs.length < 4) {
                continue;
            }
            double fwdFactor = edgeCostFactor(way, bike, fast, false);
            double revFactor = edgeCostFactor(way, bike, fast, true);
            if (fwdFactor < 0.0 && revFactor < 0.0) {
                continue;
            }

            String streetName = way.name != null ? way.name.trim() : "";
            double[] coords = way.latLonPairs;
            int pairLimit = (coords.length / 2) * 2;
            int prevNode = -1;
            double prevLat = Double.NaN;
            double prevLon = Double.NaN;

            for (int i = 0; i < pairLimit; i += 2) {
                double lat = coords[i];
                double lon = coords[i + 1];
                if (!BookmarkItem.isValidCoordinate(lat, lon)) {
                    prevNode = -1;
                    continue;
                }
                int currNode = getOrCreateNode(lat, lon, keyToIndex, nodeCoords, adj);
                if (prevNode >= 0 && currNode != prevNode) {
                    double segMeters = GeoMath.haversineMeters(prevLat, prevLon, lat, lon);
                    if (!Double.isNaN(segMeters) && segMeters > 0.0) {
                        if (fwdFactor >= 0.0) {
                            addOrUpdateEdge(adj.get(prevNode), currNode, segMeters * fwdFactor, streetName);
                        }
                        if (revFactor >= 0.0) {
                            addOrUpdateEdge(adj.get(currNode), prevNode, segMeters * revFactor, streetName);
                        }
                    }
                }
                prevNode = currNode;
                prevLat = lat;
                prevLon = lon;
            }
        }

        int nodeCount = nodeCoords.size();
        if (nodeCount == 0) {
            return null;
        }

        int startNode = findNearestNode(startLat, startLon, nodeCoords, adj, true);
        int endNode = findNearestNode(endLat, endLon, nodeCoords, adj, false);
        if (startNode < 0 || endNode < 0) {
            return null;
        }

        int[] parentNode = new int[nodeCount];
        String[] parentStreet = new String[nodeCount];
        Arrays.fill(parentNode, -1);

        if (startNode != endNode) {
            double[] gScore = new double[nodeCount];
            Arrays.fill(gScore, Double.POSITIVE_INFINITY);
            boolean[] closed = new boolean[nodeCount];

            gScore[startNode] = 0.0;
            MinHeap open = new MinHeap();
            double[] startPt = nodeCoords.get(startNode);
            double hStart = GeoMath.haversineMeters(startPt[0], startPt[1], endLat, endLon) * HEURISTIC_MIN_FACTOR;
            open.push(startNode, hStart);

            // No cap on expansions: the graph is already built and in memory, and each node is
            // expanded at most once, so the search is bounded by its size. A cap of 25,000 used
            // to end searches in Tokyo from about 5 km (220,000 road points at 6 km), although the
            // route was there; searching the whole graph took about 0.1 s more on a PC.
            boolean found = false;
            while (!open.isEmpty()) {
                int current = open.popNode();
                if (closed[current]) {
                    continue;
                }
                if (current == endNode) {
                    found = true;
                    break;
                }
                closed[current] = true;

                List<Edge> edges = adj.get(current);
                double gCurrent = gScore[current];
                for (int i = 0; i < edges.size(); i++) {
                    Edge e = edges.get(i);
                    int next = e.to;
                    if (closed[next]) {
                        continue;
                    }
                    double tentativeG = gCurrent + e.cost;
                    if (tentativeG < gScore[next]) {
                        gScore[next] = tentativeG;
                        parentNode[next] = current;
                        parentStreet[next] = e.streetName;
                        double[] nextPt = nodeCoords.get(next);
                        double h = GeoMath.haversineMeters(nextPt[0], nextPt[1], endLat, endLon) * HEURISTIC_MIN_FACTOR;
                        open.push(next, tentativeG + h);
                    }
                }
            }
            if (!found) {
                return null;
            }
        }

        // Reconstruct node sequence from startNode to endNode.
        List<Integer> revPath = new ArrayList<Integer>();
        List<String> revStreets = new ArrayList<String>();
        int cur = endNode;
        while (cur != -1) {
            revPath.add(Integer.valueOf(cur));
            if (cur == startNode) {
                break;
            }
            revStreets.add(parentStreet[cur] != null ? parentStreet[cur] : "");
            cur = parentNode[cur];
        }
        if (revPath.isEmpty() || revPath.get(revPath.size() - 1).intValue() != startNode) {
            return null;
        }
        Collections.reverse(revPath);
        Collections.reverse(revStreets);

        List<double[]> points = new ArrayList<double[]>(revPath.size() + 2);
        List<String> outStreets = new ArrayList<String>(revPath.size() + 2);
        List<String> inStreets = new ArrayList<String>(revPath.size() + 2);

        double[] firstNodePt = nodeCoords.get(revPath.get(0).intValue());
        double startOffset = GeoMath.haversineMeters(startLat, startLon, firstNodePt[0], firstNodePt[1]);
        if (!Double.isNaN(startOffset) && startOffset >= 2.0) {
            points.add(new double[] { startLat, startLon, Double.NaN });
            outStreets.add(revStreets.isEmpty() ? "" : revStreets.get(0));
            inStreets.add("");
        }

        for (int i = 0; i < revPath.size(); i++) {
            double[] pt = nodeCoords.get(revPath.get(i).intValue());
            String outName = i < revStreets.size() ? revStreets.get(i) : "";
            String inName = i > 0 ? revStreets.get(i - 1) : (revStreets.isEmpty() ? "" : revStreets.get(0));
            points.add(new double[] { pt[0], pt[1], Double.NaN });
            outStreets.add(outName);
            inStreets.add(inName);
        }

        double[] lastPoint = points.get(points.size() - 1);
        double endOffset = GeoMath.haversineMeters(lastPoint[0], lastPoint[1], endLat, endLon);
        if (!Double.isNaN(endOffset) && endOffset >= 2.0) {
            String tailStreet = revStreets.isEmpty() ? "" : revStreets.get(revStreets.size() - 1);
            if (!outStreets.isEmpty() && outStreets.get(outStreets.size() - 1).isEmpty()) {
                outStreets.set(outStreets.size() - 1, tailStreet);
            }
            points.add(new double[] { endLat, endLon, Double.NaN });
            outStreets.add("");
            inStreets.add(tailStreet);
        }

        if (points.size() < 2) {
            points.add(new double[] { endLat, endLon, Double.NaN });
            outStreets.add("");
            inStreets.add("");
        }

        double[] cumulative = new double[points.size()];
        cumulative[0] = 0.0;
        for (int i = 1; i < points.size(); i++) {
            double[] prev = points.get(i - 1);
            double[] curr = points.get(i);
            double d = GeoMath.haversineMeters(prev[0], prev[1], curr[0], curr[1]);
            cumulative[i] = cumulative[i - 1] + (!Double.isNaN(d) && !Double.isInfinite(d) ? d : 0.0);
        }
        double totalDistance = cumulative[points.size() - 1];

        List<List<double[]>> segments = Collections.singletonList(points);
        List<TurnCue> rawCues = GpxCodec.synthesizeTurnCues(segments, points, cumulative);
        List<TurnCue> enrichedCues = new ArrayList<TurnCue>(rawCues.size());
        for (int i = 0; i < rawCues.size(); i++) {
            TurnCue cue = rawCues.get(i);
            int idx = cue.getTrackIndex();
            String street = "";
            if (idx >= 0 && idx < points.size()) {
                if (cue.getManeuver() == TurnCue.Maneuver.ARRIVE) {
                    street = inStreets.get(idx);
                } else {
                    street = outStreets.get(idx);
                    if (street.isEmpty()) {
                        street = inStreets.get(idx);
                    }
                }
            }
            enrichedCues.add(new TurnCue(
                    cue.getLat(),
                    cue.getLon(),
                    idx,
                    cue.getManeuver(),
                    cue.getInstruction(),
                    street,
                    cue.getDistanceFromStartMeters()
            ));
        }

        if (enrichedCues.isEmpty() && points.size() >= 2) {
            double[] lastPt = points.get(points.size() - 1);
            String arrStreet = inStreets.get(points.size() - 1);
            enrichedCues.add(new TurnCue(
                    lastPt[0],
                    lastPt[1],
                    points.size() - 1,
                    TurnCue.Maneuver.ARRIVE,
                    "",
                    arrStreet,
                    totalDistance
            ));
        }

        return new GpxCodec.GpxRoute(points, segments, enrichedCues, totalDistance);
    }

    private static int getOrCreateNode(
            double lat,
            double lon,
            Map<Long, Integer> keyToIndex,
            List<double[]> nodeCoords,
            List<List<Edge>> adj) {
        long key = quantizeLatLon(lat, lon);
        Integer existing = keyToIndex.get(Long.valueOf(key));
        if (existing != null) {
            return existing.intValue();
        }
        int idx = nodeCoords.size();
        keyToIndex.put(Long.valueOf(key), Integer.valueOf(idx));
        nodeCoords.add(new double[] { lat, lon });
        adj.add(new ArrayList<Edge>(4));
        return idx;
    }

    private static long quantizeLatLon(double lat, double lon) {
        long qLat = Math.round(lat * 100000.0);
        long qLon = Math.round(lon * 100000.0);
        return (qLat << 32) | (qLon & 0xFFFFFFFFL);
    }

    private static int findNearestNode(
            double targetLat,
            double targetLon,
            List<double[]> nodeCoords,
            List<List<Edge>> adj,
            boolean requireOutgoing) {
        int bestNode = -1;
        double bestDist = MAX_SNAP_DISTANCE_METERS;
        for (int i = 0; i < nodeCoords.size(); i++) {
            if (requireOutgoing && adj.get(i).isEmpty()) {
                continue;
            }
            double[] pt = nodeCoords.get(i);
            double d = GeoMath.haversineMeters(targetLat, targetLon, pt[0], pt[1]);
            if (!Double.isNaN(d) && d <= bestDist) {
                bestDist = d;
                bestNode = i;
            }
        }
        return bestNode;
    }

    private static String normalizeTag(String value) {
        return value != null ? value.trim().toLowerCase(Locale.ROOT) : "";
    }

    private static void addOrUpdateEdge(List<Edge> edges, int to, double cost, String streetName) {
        for (int i = 0; i < edges.size(); i++) {
            Edge existing = edges.get(i);
            if (existing.to == to) {
                boolean betterName = Math.abs(cost - existing.cost) < 1e-6
                        && existing.streetName.isEmpty()
                        && streetName != null
                        && !streetName.isEmpty();
                if (cost < existing.cost || betterName) {
                    edges.set(i, new Edge(to, cost, streetName != null ? streetName : existing.streetName));
                }
                return;
            }
        }
        edges.add(new Edge(to, cost, streetName));
    }

    private static boolean isExplicitlyAllowed(String tag) {
        return "yes".equals(tag) || "permissive".equals(tag) || "designated".equals(tag);
    }
}
