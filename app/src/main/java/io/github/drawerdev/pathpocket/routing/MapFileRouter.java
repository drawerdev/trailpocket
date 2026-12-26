// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.routing;

import android.content.Context;

import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.Tag;
import org.mapsforge.core.model.Tile;
import org.mapsforge.core.util.MercatorProjection;
import org.mapsforge.map.datastore.MapReadResult;
import org.mapsforge.map.datastore.Way;
import org.mapsforge.map.reader.MapFile;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import io.github.drawerdev.pathpocket.core.PlainNameMapFile;
import io.github.drawerdev.pathpocket.core.BookmarkItem;
import io.github.drawerdev.pathpocket.core.Cancellation;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.GpxCodec;
import io.github.drawerdev.pathpocket.core.RoadGraphRouter;
import io.github.drawerdev.pathpocket.data.StorageLocator;

/**
 * Built-in offline router that extracts road ways directly from installed Mapsforge {@code .map}
 * files and computes pedestrian or bicycle routes via {@link RoadGraphRouter} without BRouter.
 */
public final class MapFileRouter {

    private static final byte ROUTING_ZOOM = 14;
    private static final int DEFAULT_TILE_SIZE = 256;
    private static final double MIN_ROUTE_AIR_METERS = 15.0;
    /** Longest straight-line distance the built-in router tries. */
    public static final double MAX_ROUTE_AIR_METERS = 25000.0;
    private static final int MAX_TILES = 64;

    /**
     * Extra heap the compressed intersection graph (primitive forward-star arrays and temporary
     * vertex index map during build) needs for each road point read, on top of the points
     * themselves (~35 bytes/point for the arrays alone, ~45 bytes/point peak during construction
     * as measured on a PC over Tokyo).
     */
    private static final long GRAPH_BYTES_PER_POINT = 50L;
    /** Room kept for reading one more tile of map data (dense city tiles are a few MB). */
    private static final long TILE_READ_RESERVE_BYTES = 8L * 1024L * 1024L;
    /** Share of the maximum heap the routing may plan to fill, leaving room for drawing the map. */
    private static final double HEAP_BUDGET_FRACTION = 0.85;

    /** What the built-in router found. */
    public static final class Result {
        /** The route, or {@code null} when none was found. */
        public final GpxCodec.GpxRoute route;
        /**
         * {@code true} when reading stopped early because the heap would not hold the whole
         * area, so a failure may mean "too far for this device" rather than "no road".
         */
        public final boolean memoryLimited;
        /** {@code true} when the calculation was cancelled before it could finish. */
        public final boolean cancelled;

        Result(GpxCodec.GpxRoute route, boolean memoryLimited) {
            this(route, memoryLimited, false);
        }

        private Result(GpxCodec.GpxRoute route, boolean memoryLimited, boolean cancelled) {
            this.route = route;
            this.memoryLimited = memoryLimited;
            this.cancelled = cancelled;
        }

        public boolean hasRoute() {
            return route != null && !route.getTrackPoints().isEmpty();
        }
    }

    private static final Result NONE = new Result(null, false);
    private static final Result CANCELLED = new Result(null, false, true);

    private static final class TileCandidate {
        final Tile tile;
        final double corridorDistMeters;

        TileCandidate(Tile tile, double corridorDistMeters) {
            this.tile = tile;
            this.corridorDistMeters = corridorDistMeters;
        }
    }

    private MapFileRouter() {
    }

    /** Whether the points are too far apart for the built-in router, whatever the maps hold. */
    public static boolean isTooFar(double startLat, double startLon, double endLat, double endLon) {
        return GeoMath.haversineMeters(startLat, startLon, endLat, endLon) > MAX_ROUTE_AIR_METERS;
    }

    /**
     * Calculates a road-following route using locally installed {@code .map} files.
     *
     * <p>Reads tiles nearest the straight line first and stops reading when the road graph would
     * not fit in the heap, then routes on what it has. A device with a small heap therefore gets
     * a straight-line guide for a far destination instead of running out of memory.
     *
     * @return the outcome; its route is {@code null} when out of range, no map covers the area,
     *         or no connected road path exists
     */
    public static Result calculateRoute(
            Context context,
            double startLat,
            double startLon,
            double endLat,
            double endLon,
            String vehicleMode,
            boolean fast) {
        return calculateRoute(
                context, startLat, startLon, endLat, endLon, vehicleMode, fast, null);
    }

    /**
     * Same as the seven-argument {@code calculateRoute}, but stops soon after
     * {@code cancellation} (may be {@code null}) reports cancelled, with
     * {@link Result#cancelled} set.
     */
    public static Result calculateRoute(
            Context context,
            double startLat,
            double startLon,
            double endLat,
            double endLon,
            String vehicleMode,
            boolean fast,
            Cancellation cancellation) {
        if (isCancelled(cancellation)) {
            return CANCELLED;
        }
        if (context == null
                || !BookmarkItem.isValidCoordinate(startLat, startLon)
                || !BookmarkItem.isValidCoordinate(endLat, endLon)) {
            return NONE;
        }
        double airDist = GeoMath.haversineMeters(startLat, startLon, endLat, endLon);
        if (Double.isNaN(airDist) || airDist < MIN_ROUTE_AIR_METERS || airDist > MAX_ROUTE_AIR_METERS) {
            return NONE;
        }

        List<File> mapFiles = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_MAPS, ".map");
        if (mapFiles.isEmpty()) {
            return NONE;
        }

        List<Tile> tiles = collectCorridorTiles(startLat, startLon, endLat, endLon, airDist);
        if (tiles.isEmpty()) {
            return NONE;
        }

        Runtime rt = Runtime.getRuntime();
        long heapBudget = (long) (rt.maxMemory() * HEAP_BUDGET_FRACTION);
        boolean memoryLimited = false;
        long roadPoints = 0L;
        boolean bike = "bicycle".equals(vehicleMode);

        List<RoadGraphRouter.RoadWay> roadWays = new ArrayList<RoadGraphRouter.RoadWay>(512);
        for (int f = 0; f < mapFiles.size() && !memoryLimited; f++) {
            if (isCancelled(cancellation)) {
                return CANCELLED;
            }
            MapFile mapFile = null;
            try {
                mapFile = new PlainNameMapFile(mapFiles.get(f));
                for (int t = 0; t < tiles.size(); t++) {
                    Tile tile = tiles.get(t);
                    if (!mapFile.supportsTile(tile)) {
                        continue;
                    }
                    if (isCancelled(cancellation)) {
                        return CANCELLED;
                    }
                    if (!fitsHeap(rt, roadPoints, heapBudget)) {
                        memoryLimited = true;
                        break;
                    }
                    MapReadResult res = readTileDataWithSteps(mapFile, tile);
                    if (isCancelled(cancellation)) {
                        return CANCELLED;
                    }
                    if (res != null && res.ways != null) {
                        roadPoints += extractRoadWays(res.ways, roadWays, bike, fast);
                    }
                    res = null;
                }
            } catch (OutOfMemoryError e) {
                memoryLimited = true;
            } catch (Throwable ignored) {
            } finally {
                if (mapFile != null) {
                    try {
                        mapFile.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        if (isCancelled(cancellation)) {
            return CANCELLED;
        }
        if (roadWays.isEmpty()) {
            return new Result(null, memoryLimited);
        }
        try {
            GpxCodec.GpxRoute route = RoadGraphRouter.route(
                    roadWays, startLat, startLon, endLat, endLon, vehicleMode, fast,
                    cancellation);
            if (route == null && isCancelled(cancellation)) {
                return CANCELLED;
            }
            return new Result(route, memoryLimited);
        } catch (OutOfMemoryError e) {
            // Last resort: the graph is unreachable once route() has thrown, so the heap recovers.
            return new Result(null, true);
        }
    }

    private static boolean isCancelled(Cancellation cancellation) {
        return cancellation != null && cancellation.isCancelled();
    }

    /**
     * Reads base-zoom road data using a z16 tile range inside {@code z14Tile}.
     * Mapsforge stores {@code highway=steps} with {@code zoom-appear=16}, so querying at z14
     * omits staircases even though both live in the same zoom-interval base block.
     */
    private static MapReadResult readTileDataWithSteps(MapFile mapFile, Tile z14Tile) {
        int ulX = z14Tile.tileX << 2;
        int ulY = z14Tile.tileY << 2;
        Tile ul = new Tile(ulX, ulY, (byte) 16, z14Tile.tileSize);
        Tile lr = new Tile(ulX + 3, ulY + 3, (byte) 16, z14Tile.tileSize);
        return mapFile.readMapData(ul, lr);
    }

    /**
     * Whether the heap can take one more tile and still build the graph for every road point read
     * so far.
     */
    static boolean fitsHeap(Runtime rt, long roadPoints, long heapBudget) {
        long used = rt.totalMemory() - rt.freeMemory();
        return fitsHeap(used, roadPoints, heapBudget);
    }

    static boolean fitsHeap(long usedBytes, long roadPoints, long heapBudget) {
        long planned = usedBytes + roadPoints * GRAPH_BYTES_PER_POINT + TILE_READ_RESERVE_BYTES;
        return planned <= heapBudget;
    }

    private static List<Tile> collectCorridorTiles(
            double startLat,
            double startLon,
            double endLat,
            double endLon,
            double airDist) {
        double padDeg = Math.max(0.006, Math.min(0.022, (airDist / 111000.0) * 0.35));
        double minLat = Math.max(-85.0, Math.min(startLat, endLat) - padDeg);
        double maxLat = Math.min(85.0, Math.max(startLat, endLat) + padDeg);
        double minLon = Math.max(-180.0, Math.min(startLon, endLon) - padDeg);
        double maxLon = Math.min(180.0, Math.max(startLon, endLon) + padDeg);

        int maxTile = Tile.getMaxTileNumber(ROUTING_ZOOM);
        int xMin = clampTile(MercatorProjection.longitudeToTileX(minLon, ROUTING_ZOOM), maxTile);
        int xMax = clampTile(MercatorProjection.longitudeToTileX(maxLon, ROUTING_ZOOM), maxTile);
        int yMin = clampTile(MercatorProjection.latitudeToTileY(maxLat, ROUTING_ZOOM), maxTile);
        int yMax = clampTile(MercatorProjection.latitudeToTileY(minLat, ROUTING_ZOOM), maxTile);

        double maxCorridorDist = Math.max(1200.0, airDist * 0.55 + 1200.0);
        List<TileCandidate> candidates = new ArrayList<TileCandidate>();

        for (int ty = yMin; ty <= yMax; ty++) {
            for (int tx = xMin; tx <= xMax; tx++) {
                Tile tile = new Tile(tx, ty, ROUTING_ZOOM, DEFAULT_TILE_SIZE);
                LatLong center = tile.getBoundingBox().getCenterPoint();
                double d = GeoMath.distanceToSegmentMeters(
                        center.latitude, center.longitude,
                        startLat, startLon,
                        endLat, endLon);
                if (!Double.isNaN(d) && d <= maxCorridorDist) {
                    candidates.add(new TileCandidate(tile, d));
                }
            }
        }

        // Nearest the straight line first: when the heap budget stops reading early, the tiles
        // most likely to hold the route are already in.
        Collections.sort(candidates, new Comparator<TileCandidate>() {
            @Override
            public int compare(TileCandidate a, TileCandidate b) {
                return Double.compare(a.corridorDistMeters, b.corridorDistMeters);
            }
        });

        int count = Math.min(MAX_TILES, candidates.size());
        List<Tile> selected = new ArrayList<Tile>(count);
        for (int i = 0; i < count; i++) {
            selected.add(candidates.get(i).tile);
        }
        return selected;
    }

    /** @return the number of road points added */
    private static int extractRoadWays(
            List<Way> ways,
            List<RoadGraphRouter.RoadWay> out,
            boolean bike,
            boolean fast) {
        int added = 0;
        for (int i = 0; i < ways.size(); i++) {
            Way way = ways.get(i);
            if (way == null || way.latLongs == null || way.tags == null || way.tags.isEmpty()) {
                continue;
            }
            String highway = null;
            String name = null;
            String oneway = null;
            String access = null;
            String foot = null;
            String bicycle = null;

            for (int t = 0; t < way.tags.size(); t++) {
                Tag tag = way.tags.get(t);
                if (tag == null || tag.key == null || tag.value == null) {
                    continue;
                }
                String k = tag.key;
                if ("highway".equals(k)) {
                    highway = tag.value;
                } else if ("name".equals(k)) {
                    name = tag.value;
                } else if ("oneway".equals(k)) {
                    oneway = tag.value;
                } else if ("access".equals(k)) {
                    access = tag.value;
                } else if ("foot".equals(k)) {
                    foot = tag.value;
                } else if ("bicycle".equals(k)) {
                    bicycle = tag.value;
                }
            }
            if (highway == null || highway.isEmpty()
                    || !RoadGraphRouter.isPassable(highway, oneway, access, foot, bicycle, bike, fast)) {
                continue;
            }

            for (int p = 0; p < way.latLongs.length; p++) {
                LatLong[] ring = way.latLongs[p];
                if (ring == null || ring.length < 2) {
                    continue;
                }
                int[] pairsE7 = new int[ring.length * 2];
                for (int k = 0; k < ring.length; k++) {
                    LatLong pt = ring[k];
                    pairsE7[k * 2] = (int) Math.round(pt.latitude * 1e7);
                    pairsE7[k * 2 + 1] = (int) Math.round(pt.longitude * 1e7);
                }
                out.add(new RoadGraphRouter.RoadWay(pairsE7, highway, name, oneway, access, foot, bicycle));
                added += ring.length;
            }
        }
        return added;
    }

    private static int clampTile(int tile, int maxTile) {
        if (tile < 0) {
            return 0;
        }
        return tile > maxTile ? maxTile : tile;
    }
}
