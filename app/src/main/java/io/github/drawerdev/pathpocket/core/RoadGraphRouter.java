// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure Java offline A* road-graph router operating on polyline ways extracted from vector maps.
 * Supports pedestrian ({@code foot}) and cycling ({@code bicycle}) profiles with one-way,
 * access, and highway weighting rules, producing a {@link GpxCodec.GpxRoute} with {@link TurnCue}s.
 *
 * <p>Only road intersections, endpoints, and snap candidates near the start or goal become graph
 * nodes; intermediate shape points are collapsed into direct node-to-node edges stored in primitive
 * arrays and restored when building the route geometry.
 */
public final class RoadGraphRouter {

    private static final double MAX_SNAP_DISTANCE_METERS = 350.0;
    private static final double SNAP_COST_FACTOR = 6.0;
    private static final double HEURISTIC_MIN_FACTOR = 0.80;
    private static final int MAX_VERTICES_PER_EDGE = 30000;

    /**
     * Immutable road polyline with OSM routing tags. Coordinates can be supplied either as
     * {@code double[]} pairs or compact {@code int[]} E7 pairs (microdegrees * 10).
     */
    public static final class RoadWay {
        public final double[] latLonPairs;
        public final int[] latLonE7;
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
            this.latLonE7 = null;
            this.highway = highway;
            this.name = name != null ? name : "";
            this.oneway = oneway;
            this.access = access;
            this.foot = foot;
            this.bicycle = bicycle;
        }

        public RoadWay(
                int[] latLonE7,
                String highway,
                String name,
                String oneway,
                String access,
                String foot,
                String bicycle) {
            this.latLonPairs = null;
            this.latLonE7 = latLonE7;
            this.highway = highway;
            this.name = name != null ? name : "";
            this.oneway = oneway;
            this.access = access;
            this.foot = foot;
            this.bicycle = bicycle;
        }

        public int pointCount() {
            if (latLonE7 != null) {
                return latLonE7.length / 2;
            }
            return latLonPairs != null ? (latLonPairs.length / 2) : 0;
        }

        public double lat(int index) {
            if (latLonE7 != null) {
                return latLonE7[index * 2] * 1e-7;
            }
            return latLonPairs[index * 2];
        }

        public double lon(int index) {
            if (latLonE7 != null) {
                return latLonE7[index * 2 + 1] * 1e-7;
            }
            return latLonPairs[index * 2 + 1];
        }

        int latE7(int index) {
            if (latLonE7 != null) {
                return latLonE7[index * 2];
            }
            return (int) Math.round(latLonPairs[index * 2] * 1e7);
        }

        int lonE7(int index) {
            if (latLonE7 != null) {
                return latLonE7[index * 2 + 1];
            }
            return (int) Math.round(latLonPairs[index * 2 + 1] * 1e7);
        }
    }

    /** Graph size exposed to unit tests to verify shape vertices stay collapsed. */
    static final class GraphStats {
        final int nodeCount;
        final int edgeCount;

        GraphStats(int nodeCount, int edgeCount) {
            this.nodeCount = nodeCount;
            this.edgeCount = edgeCount;
        }
    }

    /** Primitive open-addressing map from quantized coordinate keys to vertex state/node index. */
    private static final class LongIntMap {
        private static final long EMPTY = Long.MIN_VALUE;
        private long[] keys;
        private int[] vals;
        private int mask;
        private int size;
        private int threshold;

        LongIntMap(int expectedEntries) {
            int cap = 256;
            long target = Math.max(256L, (long) (expectedEntries / 0.65) + 1L);
            while (cap < target && cap < (1 << 24)) {
                cap <<= 1;
            }
            keys = new long[cap];
            Arrays.fill(keys, EMPTY);
            vals = new int[cap];
            mask = cap - 1;
            threshold = (int) (cap * 0.70);
        }

        int get(long key) {
            int idx = mix(key) & mask;
            while (true) {
                long k = keys[idx];
                if (k == key) {
                    return vals[idx];
                }
                if (k == EMPTY) {
                    return 0;
                }
                idx = (idx + 1) & mask;
            }
        }

        void put(long key, int val) {
            if (size >= threshold) {
                rehash();
            }
            int idx = mix(key) & mask;
            while (true) {
                long k = keys[idx];
                if (k == EMPTY) {
                    keys[idx] = key;
                    vals[idx] = val;
                    size++;
                    return;
                }
                if (k == key) {
                    vals[idx] = val;
                    return;
                }
                idx = (idx + 1) & mask;
            }
        }

        private void rehash() {
            long[] oldKeys = keys;
            int[] oldVals = vals;
            int newCap = oldKeys.length << 1;
            keys = new long[newCap];
            Arrays.fill(keys, EMPTY);
            vals = new int[newCap];
            mask = newCap - 1;
            threshold = (int) (newCap * 0.70);
            for (int i = 0; i < oldKeys.length; i++) {
                long k = oldKeys[i];
                if (k != EMPTY) {
                    int idx = mix(k) & mask;
                    while (keys[idx] != EMPTY) {
                        idx = (idx + 1) & mask;
                    }
                    keys[idx] = k;
                    vals[idx] = oldVals[i];
                }
            }
        }

        private static int mix(long k) {
            k ^= k >>> 33;
            k *= 0xff51afd7ed558ccdL;
            k ^= k >>> 33;
            return (int) k;
        }
    }

    private static final class BuiltGraph {
        int nodeCount;
        int[] nodeLatE7;
        int[] nodeLonE7;
        int[] head;
        boolean[] hasIncoming;
        int edgeCount;
        int[] edgeTo;
        int[] edgeNext;
        float[] edgeCost;
        int[] edgeWayIdx;
        int[] edgeVertSpan;

        BuiltGraph(int initialNodeCap) {
            nodeLatE7 = new int[initialNodeCap];
            nodeLonE7 = new int[initialNodeCap];
        }

        int addNode(int latE7, int lonE7) {
            if (nodeCount == nodeLatE7.length) {
                int newCap = nodeLatE7.length * 2;
                nodeLatE7 = Arrays.copyOf(nodeLatE7, newCap);
                nodeLonE7 = Arrays.copyOf(nodeLonE7, newCap);
            }
            int idx = nodeCount++;
            nodeLatE7[idx] = latE7;
            nodeLonE7[idx] = lonE7;
            return idx;
        }

        void initEdges() {
            head = new int[nodeCount];
            Arrays.fill(head, -1);
            hasIncoming = new boolean[nodeCount];
            int edgeCap = Math.max(256, nodeCount * 3);
            edgeTo = new int[edgeCap];
            edgeNext = new int[edgeCap];
            edgeCost = new float[edgeCap];
            edgeWayIdx = new int[edgeCap];
            edgeVertSpan = new int[edgeCap];
        }

        void addOrUpdateEdge(
                List<RoadWay> ways,
                int from,
                int to,
                float cost,
                int wayIdx,
                int fromVert,
                int toVert) {
            int span = ((fromVert & 0xFFFF) << 16) | (toVert & 0xFFFF);
            for (int e = head[from]; e != -1; e = edgeNext[e]) {
                if (edgeTo[e] == to) {
                    String existingStreet = trimmedStreet(ways.get(edgeWayIdx[e]));
                    String newStreet = trimmedStreet(ways.get(wayIdx));
                    boolean betterName = Math.abs(cost - edgeCost[e]) < 1e-4f
                            && existingStreet.isEmpty()
                            && !newStreet.isEmpty();
                    if (cost < edgeCost[e] || betterName) {
                        edgeCost[e] = cost;
                        edgeWayIdx[e] = wayIdx;
                        edgeVertSpan[e] = span;
                    }
                    hasIncoming[to] = true;
                    return;
                }
            }
            if (edgeCount == edgeTo.length) {
                int newCap = edgeTo.length * 2;
                edgeTo = Arrays.copyOf(edgeTo, newCap);
                edgeNext = Arrays.copyOf(edgeNext, newCap);
                edgeCost = Arrays.copyOf(edgeCost, newCap);
                edgeWayIdx = Arrays.copyOf(edgeWayIdx, newCap);
                edgeVertSpan = Arrays.copyOf(edgeVertSpan, newCap);
            }
            int e = edgeCount++;
            edgeTo[e] = to;
            edgeCost[e] = cost;
            edgeWayIdx[e] = wayIdx;
            edgeVertSpan[e] = span;
            edgeNext[e] = head[from];
            head[from] = e;
            hasIncoming[to] = true;
        }
    }

    private static final class MinHeap {
        private int[] nodes = new int[256];
        private float[] fScores = new float[256];
        private int size;

        void push(int node, float f) {
            if (size == nodes.length) {
                int newCap = nodes.length * 2;
                nodes = Arrays.copyOf(nodes, newCap);
                fScores = Arrays.copyOf(fScores, newCap);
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
                float lastF = fScores[lastIdx];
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
        return edgeCostFactor(way.highway, way.oneway, way.access, way.foot, way.bicycle,
                bike, fast, reverseDir);
    }

    /**
     * Evaluates the traversal cost multiplier directly from OSM tags without allocating a
     * {@link RoadWay}.
     */
    public static double edgeCostFactor(
            String highway,
            String oneway,
            String access,
            String foot,
            String bicycle,
            boolean bike,
            boolean fast,
            boolean reverseDir) {
        String hw = normalizeTag(highway);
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

        String acc = normalizeTag(access);
        String ft = normalizeTag(foot);
        String bic = normalizeTag(bicycle);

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
            String ow = normalizeTag(oneway);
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

    /** Returns {@code true} if the way can be traversed in at least one direction. */
    public static boolean isPassable(RoadWay way, boolean bike, boolean fast) {
        if (way == null) {
            return false;
        }
        return edgeCostFactor(way, bike, fast, false) >= 0.0
                || edgeCostFactor(way, bike, fast, true) >= 0.0;
    }

    /** Returns {@code true} if the road tags allow traversal in at least one direction. */
    public static boolean isPassable(
            String highway,
            String oneway,
            String access,
            String foot,
            String bicycle,
            boolean bike,
            boolean fast) {
        return edgeCostFactor(highway, oneway, access, foot, bicycle, bike, fast, false) >= 0.0
                || edgeCostFactor(highway, oneway, access, foot, bicycle, bike, fast, true) >= 0.0;
    }

    /** Builds the compressed graph without running A*, for unit tests. */
    static GraphStats inspectGraph(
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
            return new GraphStats(0, 0);
        }
        boolean bike = "bicycle".equals(vehicleMode);
        BuiltGraph g = buildGraph(ways, new Ends(startLat, startLon, endLat, endLon), bike, fast, null);
        return g == null ? new GraphStats(0, 0) : new GraphStats(g.nodeCount, g.edgeCount);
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
        return route(ways, startLat, startLon, endLat, endLon, vehicleMode, fast, null);
    }

    /**
     * Same as the seven-argument {@code route}, but gives up with {@code null} soon after
     * {@code cancellation} (may be {@code null}) reports cancelled.
     */
    public static GpxCodec.GpxRoute route(
            List<RoadWay> ways,
            double startLat,
            double startLon,
            double endLat,
            double endLon,
            String vehicleMode,
            boolean fast,
            Cancellation cancellation) {
        if (ways == null || ways.isEmpty()
                || !BookmarkItem.isValidCoordinate(startLat, startLon)
                || !BookmarkItem.isValidCoordinate(endLat, endLon)) {
            return null;
        }
        return route(ways, new Ends(startLat, startLon, endLat, endLon),
                "bicycle".equals(vehicleMode), fast, cancellation);
    }

    /**
     * Where a route starts and ends, held in an object for the sake of Android 7.0. It swaps a
     * long-running loop for compiled code while the loop runs, and then loses double parameters
     * of that method: the destination became garbage, so the first route after opening the app
     * always failed (seen on an SO-02H). Methods with long loops here take this, not doubles.
     * proguard-rules.pro keeps R8 from taking it apart again.
     */
    static final class Ends {
        final double startLat;
        final double startLon;
        final double endLat;
        final double endLon;

        Ends(double startLat, double startLon, double endLat, double endLon) {
            this.startLat = startLat;
            this.startLon = startLon;
            this.endLat = endLat;
            this.endLon = endLon;
        }
    }

    private static GpxCodec.GpxRoute route(
            List<RoadWay> ways, Ends ends, boolean bike, boolean fast, Cancellation cancellation) {
        BuiltGraph graph = buildGraph(ways, ends, bike, fast, cancellation);
        if (graph == null || graph.nodeCount == 0) {
            return null;
        }

        SnapCandidates startCands = findSnapCandidates(ends, graph, true);
        SnapCandidates endCands = findSnapCandidates(ends, graph, false);
        if (startCands.count == 0 || endCands.count == 0) {
            return null;
        }

        int nodeCount = graph.nodeCount;
        int goalNode = nodeCount;
        int totalNodes = nodeCount + 1;
        int[] parentNode = new int[totalNodes];
        int[] parentEdge = new int[totalNodes];
        Arrays.fill(parentNode, -1);
        Arrays.fill(parentEdge, -1);

        float[] gScore = new float[totalNodes];
        Arrays.fill(gScore, Float.POSITIVE_INFINITY);
        boolean[] closed = new boolean[totalNodes];
        float[] endPenalty = new float[nodeCount];
        Arrays.fill(endPenalty, -1.0f);
        for (int i = 0; i < endCands.count; i++) {
            endPenalty[endCands.nodes[i]] = endCands.penalties[i];
        }

        MinHeap open = new MinHeap();
        for (int i = 0; i < startCands.count; i++) {
            int s = startCands.nodes[i];
            float penalty = startCands.penalties[i];
            if (penalty < gScore[s]) {
                gScore[s] = penalty;
                double sLat = graph.nodeLatE7[s] * 1e-7;
                double sLon = graph.nodeLonE7[s] * 1e-7;
                double h = Math.max(0.0,
                        GeoMath.haversineMeters(sLat, sLon, ends.endLat, ends.endLon) - endCands.bestDist)
                        * HEURISTIC_MIN_FACTOR;
                open.push(s, penalty + (float) h);
            }
        }

        // No cap on expansions: the graph is already built and in memory, and each node is
        // expanded at most once, so the search is bounded by its size.
        boolean found = false;
        int expansions = 0;
        while (!open.isEmpty()) {
            if ((expansions++ & 0x3FF) == 0 && isCancelled(cancellation)) {
                return null;
            }
            int current = open.popNode();
            if (closed[current]) {
                continue;
            }
            if (current == goalNode) {
                found = true;
                break;
            }
            closed[current] = true;

            float gCurrent = gScore[current];
            if (endPenalty[current] >= 0.0f) {
                float goalG = gCurrent + endPenalty[current];
                if (goalG < gScore[goalNode]) {
                    gScore[goalNode] = goalG;
                    parentNode[goalNode] = current;
                    open.push(goalNode, goalG);
                }
            }

            for (int e = graph.head[current]; e != -1; e = graph.edgeNext[e]) {
                int next = graph.edgeTo[e];
                if (closed[next]) {
                    continue;
                }
                float tentativeG = gCurrent + graph.edgeCost[e];
                if (tentativeG < gScore[next]) {
                    gScore[next] = tentativeG;
                    parentNode[next] = current;
                    parentEdge[next] = e;
                    double nextLat = graph.nodeLatE7[next] * 1e-7;
                    double nextLon = graph.nodeLonE7[next] * 1e-7;
                    double h = Math.max(0.0,
                            GeoMath.haversineMeters(nextLat, nextLon, ends.endLat, ends.endLon) - endCands.bestDist)
                            * HEURISTIC_MIN_FACTOR;
                    open.push(next, tentativeG + (float) h);
                }
            }
        }
        if (!found || parentNode[goalNode] < 0) {
            return null;
        }

        int chosenEndNode = parentNode[goalNode];
        int chosenStartNode = chosenEndNode;
        while (parentNode[chosenStartNode] >= 0) {
            chosenStartNode = parentNode[chosenStartNode];
        }

        return buildRouteFromEdges(ways, graph, chosenStartNode, chosenEndNode, parentNode, parentEdge, ends);
    }

    private static boolean isCancelled(Cancellation cancellation) {
        return cancellation != null && cancellation.isCancelled();
    }

    private static BuiltGraph buildGraph(
            List<RoadWay> ways,
            Ends ends,
            boolean bike,
            boolean fast,
            Cancellation cancellation) {
        int totalPoints = 0;
        int passableWayCount = 0;
        for (int w = 0; w < ways.size(); w++) {
            RoadWay way = ways.get(w);
            if (way == null || way.pointCount() < 2 || !isPassable(way, bike, fast)) {
                continue;
            }
            totalPoints += way.pointCount();
            passableWayCount++;
        }
        if (passableWayCount == 0) {
            return null;
        }

        double midLatRad = Math.toRadians((ends.startLat + ends.endLat) * 0.5);
        double snapLatDeg = MAX_SNAP_DISTANCE_METERS / 110000.0;
        double snapLonDeg = MAX_SNAP_DISTANCE_METERS
                / Math.max(10000.0, 111000.0 * Math.cos(midLatRad));

        int mapExpected = (int) Math.min(1 << 23, Math.max(256L, (long) (totalPoints * 0.70)));
        LongIntMap vmap = new LongIntMap(mapExpected);
        int nodeCap = Math.max(256, Math.min(totalPoints, passableWayCount * 2));
        BuiltGraph graph = new BuiltGraph(nodeCap);

        // Pass 1: register endpoints, intersections (degree > 2), and vertices near start/goal.
        for (int w = 0; w < ways.size(); w++) {
            if ((w & 0xFF) == 0 && isCancelled(cancellation)) {
                return null;
            }
            RoadWay way = ways.get(w);
            if (way == null || way.pointCount() < 2 || !isPassable(way, bike, fast)) {
                continue;
            }
            int count = way.pointCount();
            int firstValid = -1;
            int lastValid = -1;
            for (int i = 0; i < count; i++) {
                if (BookmarkItem.isValidCoordinate(way.lat(i), way.lon(i))) {
                    if (firstValid < 0) {
                        firstValid = i;
                    }
                    lastValid = i;
                }
            }
            if (firstValid < 0 || firstValid == lastValid) {
                continue;
            }

            long prevK = Long.MIN_VALUE;
            int sinceNode = 0;
            for (int i = firstValid; i <= lastValid; i++) {
                double lat = way.lat(i);
                double lon = way.lon(i);
                if (!BookmarkItem.isValidCoordinate(lat, lon)) {
                    prevK = Long.MIN_VALUE;
                    sinceNode = 0;
                    continue;
                }
                long k = quantizeLatLon(lat, lon);
                boolean prevInvalid = i > firstValid
                        && !BookmarkItem.isValidCoordinate(way.lat(i - 1), way.lon(i - 1));
                boolean nextInvalid = i < lastValid
                        && !BookmarkItem.isValidCoordinate(way.lat(i + 1), way.lon(i + 1));
                boolean forcedBoundary = (i == firstValid || i == lastValid
                        || prevInvalid || nextInvalid || sinceNode >= MAX_VERTICES_PER_EDGE);
                if (!forcedBoundary && k == prevK) {
                    sinceNode++;
                    continue;
                }
                prevK = k;
                boolean nearSnap = (Math.abs(lat - ends.startLat) <= snapLatDeg
                        && Math.abs(lon - ends.startLon) <= snapLonDeg)
                        || (Math.abs(lat - ends.endLat) <= snapLatDeg
                        && Math.abs(lon - ends.endLon) <= snapLonDeg);
                int st = vmap.get(k);
                if (st == 0 && !forcedBoundary && !nearSnap) {
                    vmap.put(k, 1);
                    sinceNode++;
                } else if (st == 0 || st == 1) {
                    int nodeIdx = graph.addNode(way.latE7(i), way.lonE7(i));
                    vmap.put(k, 2 + nodeIdx);
                    sinceNode = 0;
                } else {
                    sinceNode = 0;
                }
            }
        }
        if (graph.nodeCount == 0) {
            return null;
        }

        // Pass 2: collapse shape chains between nodes into forward-star edges.
        graph.initEdges();
        for (int w = 0; w < ways.size(); w++) {
            if ((w & 0xFF) == 0 && isCancelled(cancellation)) {
                return null;
            }
            RoadWay way = ways.get(w);
            if (way == null || way.pointCount() < 2) {
                continue;
            }
            double fwdFactor = edgeCostFactor(way, bike, fast, false);
            double revFactor = edgeCostFactor(way, bike, fast, true);
            if (fwdFactor < 0.0 && revFactor < 0.0) {
                continue;
            }

            int count = way.pointCount();
            int lastNode = -1;
            int lastVert = -1;
            double chainMeters = 0.0;
            double prevLat = Double.NaN;
            double prevLon = Double.NaN;

            for (int i = 0; i < count; i++) {
                double lat = way.lat(i);
                double lon = way.lon(i);
                if (!BookmarkItem.isValidCoordinate(lat, lon)) {
                    lastNode = -1;
                    prevLat = Double.NaN;
                    chainMeters = 0.0;
                    continue;
                }
                if (!Double.isNaN(prevLat)) {
                    double seg = GeoMath.haversineMeters(prevLat, prevLon, lat, lon);
                    if (!Double.isNaN(seg) && seg > 0.0) {
                        chainMeters += seg;
                    }
                }
                prevLat = lat;
                prevLon = lon;
                int st = vmap.get(quantizeLatLon(lat, lon));
                if (st >= 2) {
                    int currNode = st - 2;
                    if (lastNode >= 0 && currNode != lastNode && chainMeters > 0.0
                            && (i - lastVert) <= 0xFFFF) {
                        if (fwdFactor >= 0.0) {
                            graph.addOrUpdateEdge(ways, lastNode, currNode,
                                    (float) (chainMeters * fwdFactor), w, lastVert, i);
                        }
                        if (revFactor >= 0.0) {
                            graph.addOrUpdateEdge(ways, currNode, lastNode,
                                    (float) (chainMeters * revFactor), w, i, lastVert);
                        }
                    }
                    lastNode = currNode;
                    lastVert = i;
                    chainMeters = 0.0;
                }
            }
        }

        return graph;
    }

    private static GpxCodec.GpxRoute buildRouteFromEdges(
            List<RoadWay> ways,
            BuiltGraph graph,
            int chosenStartNode,
            int chosenEndNode,
            int[] parentNode,
            int[] parentEdge,
            Ends ends) {
        int edgePathLen = 0;
        for (int cur = chosenEndNode; cur != chosenStartNode; cur = parentNode[cur]) {
            if (cur < 0 || parentEdge[cur] < 0) {
                return null;
            }
            edgePathLen++;
        }
        int[] pathEdges = new int[edgePathLen];
        int cur = chosenEndNode;
        for (int i = edgePathLen - 1; i >= 0; i--) {
            pathEdges[i] = parentEdge[cur];
            cur = parentNode[cur];
        }

        int estPoints = edgePathLen * 3 + 4;
        List<double[]> points = new ArrayList<double[]>(estPoints);
        List<String> outStreets = new ArrayList<String>(estPoints);
        List<String> inStreets = new ArrayList<String>(estPoints);

        double firstLat = graph.nodeLatE7[chosenStartNode] * 1e-7;
        double firstLon = graph.nodeLonE7[chosenStartNode] * 1e-7;
        String firstStreet = edgePathLen > 0
                ? trimmedStreet(ways.get(graph.edgeWayIdx[pathEdges[0]])) : "";
        double startOffset = GeoMath.haversineMeters(ends.startLat, ends.startLon, firstLat, firstLon);
        if (!Double.isNaN(startOffset) && startOffset >= 2.0) {
            points.add(new double[] { ends.startLat, ends.startLon, Double.NaN });
            outStreets.add(firstStreet);
            inStreets.add("");
        }

        points.add(new double[] { firstLat, firstLon, Double.NaN });
        outStreets.add(firstStreet);
        inStreets.add(firstStreet);

        for (int i = 0; i < edgePathLen; i++) {
            int e = pathEdges[i];
            RoadWay way = ways.get(graph.edgeWayIdx[e]);
            String street = trimmedStreet(way);
            String nextEdgeStreet = (i + 1 < edgePathLen)
                    ? trimmedStreet(ways.get(graph.edgeWayIdx[pathEdges[i + 1]])) : "";

            int span = graph.edgeVertSpan[e];
            int fromV = (span >>> 16) & 0xFFFF;
            int toV = span & 0xFFFF;
            int step = fromV <= toV ? 1 : -1;
            for (int v = fromV + step; ; v += step) {
                double lat = way.lat(v);
                double lon = way.lon(v);
                if (BookmarkItem.isValidCoordinate(lat, lon)) {
                    boolean isLastOfEdge = (v == toV);
                    points.add(new double[] { lat, lon, Double.NaN });
                    inStreets.add(street);
                    outStreets.add(isLastOfEdge ? nextEdgeStreet : street);
                }
                if (v == toV) {
                    break;
                }
            }
        }

        double[] lastPoint = points.get(points.size() - 1);
        double endOffset = GeoMath.haversineMeters(lastPoint[0], lastPoint[1], ends.endLat, ends.endLon);
        if (!Double.isNaN(endOffset) && endOffset >= 2.0) {
            String tailStreet = edgePathLen > 0
                    ? trimmedStreet(ways.get(graph.edgeWayIdx[pathEdges[edgePathLen - 1]])) : "";
            if (!outStreets.isEmpty() && outStreets.get(outStreets.size() - 1).isEmpty()) {
                outStreets.set(outStreets.size() - 1, tailStreet);
            }
            points.add(new double[] { ends.endLat, ends.endLon, Double.NaN });
            outStreets.add("");
            inStreets.add(tailStreet);
        }

        if (points.size() < 2) {
            points.add(new double[] { ends.endLat, ends.endLon, Double.NaN });
            outStreets.add("");
            inStreets.add("");
        }

        double[] cumulative = new double[points.size()];
        cumulative[0] = 0.0;
        for (int i = 1; i < points.size(); i++) {
            double[] prev = points.get(i - 1);
            double[] curr = points.get(i);
            double d = GeoMath.haversineMeters(prev[0], prev[1], curr[0], curr[1]);
            cumulative[i] = cumulative[i - 1]
                    + (!Double.isNaN(d) && !Double.isInfinite(d) ? d : 0.0);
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

    private static String trimmedStreet(RoadWay way) {
        return (way != null && way.name != null) ? way.name.trim() : "";
    }

    private static long quantizeLatLon(double lat, double lon) {
        long qLat = Math.round(lat * 100000.0);
        long qLon = Math.round(lon * 100000.0);
        return (qLat << 32) | (qLon & 0xFFFFFFFFL);
    }

    private static final class SnapCandidates {
        final int[] nodes;
        final float[] penalties;
        final int count;
        final double bestDist;

        SnapCandidates(int[] nodes, float[] penalties, int count, double bestDist) {
            this.nodes = nodes;
            this.penalties = penalties;
            this.count = count;
            this.bestDist = bestDist;
        }
    }

    private static SnapCandidates findSnapCandidates(
            Ends ends,
            BuiltGraph graph,
            boolean atStart) {
        int cap = 16;
        int[] nodes = new int[cap];
        double[] dists = new double[cap];
        int count = 0;
        double bestDist = Double.POSITIVE_INFINITY;

        for (int i = 0; i < graph.nodeCount; i++) {
            if (atStart && graph.head[i] == -1) {
                continue;
            }
            if (!atStart && !graph.hasIncoming[i] && graph.head[i] == -1) {
                continue;
            }
            double d = GeoMath.haversineMeters(
                    atStart ? ends.startLat : ends.endLat, atStart ? ends.startLon : ends.endLon,
                    graph.nodeLatE7[i] * 1e-7, graph.nodeLonE7[i] * 1e-7);
            if (!Double.isNaN(d) && d <= MAX_SNAP_DISTANCE_METERS) {
                if (count == cap) {
                    cap *= 2;
                    nodes = Arrays.copyOf(nodes, cap);
                    dists = Arrays.copyOf(dists, cap);
                }
                nodes[count] = i;
                dists[count] = d;
                count++;
                if (d < bestDist) {
                    bestDist = d;
                }
            }
        }

        float[] penalties = new float[count];
        for (int i = 0; i < count; i++) {
            penalties[i] = (float) ((dists[i] - bestDist) * SNAP_COST_FACTOR);
        }
        return new SnapCandidates(nodes, penalties, count, count > 0 ? bestDist : 0.0);
    }

    private static String normalizeTag(String value) {
        return value != null ? value.trim().toLowerCase(Locale.ROOT) : "";
    }

    private static boolean isExplicitlyAllowed(String tag) {
        return "yes".equals(tag) || "permissive".equals(tag) || "designated".equals(tag);
    }
}
