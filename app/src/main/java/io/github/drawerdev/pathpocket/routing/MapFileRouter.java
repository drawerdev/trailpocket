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

import io.github.drawerdev.pathpocket.core.BookmarkItem;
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
    private static final double MAX_ROUTE_AIR_METERS = 15000.0;
    private static final int MAX_TILES = 36;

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

    /**
     * Calculates a road-following route using locally installed {@code .map} files.
     *
     * @return calculated {@link GpxCodec.GpxRoute}, or {@code null} when out of range, no map
     *         covers the area, or no connected road path exists
     */
    public static GpxCodec.GpxRoute calculateRoute(
            Context context,
            double startLat,
            double startLon,
            double endLat,
            double endLon,
            String vehicleMode,
            boolean fast) {
        if (context == null
                || !BookmarkItem.isValidCoordinate(startLat, startLon)
                || !BookmarkItem.isValidCoordinate(endLat, endLon)) {
            return null;
        }
        double airDist = GeoMath.haversineMeters(startLat, startLon, endLat, endLon);
        if (Double.isNaN(airDist) || airDist < MIN_ROUTE_AIR_METERS || airDist > MAX_ROUTE_AIR_METERS) {
            return null;
        }

        List<File> mapFiles = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_MAPS, ".map");
        if (mapFiles.isEmpty()) {
            return null;
        }

        List<Tile> tiles = collectCorridorTiles(startLat, startLon, endLat, endLon, airDist);
        if (tiles.isEmpty()) {
            return null;
        }

        List<RoadGraphRouter.RoadWay> roadWays = new ArrayList<RoadGraphRouter.RoadWay>(512);
        for (int f = 0; f < mapFiles.size(); f++) {
            MapFile mapFile = null;
            try {
                mapFile = new MapFile(mapFiles.get(f));
                for (int t = 0; t < tiles.size(); t++) {
                    Tile tile = tiles.get(t);
                    if (!mapFile.supportsTile(tile)) {
                        continue;
                    }
                    MapReadResult res = mapFile.readMapData(tile);
                    if (res != null && res.ways != null) {
                        extractRoadWays(res.ways, roadWays);
                    }
                }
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

        if (roadWays.isEmpty()) {
            return null;
        }
        return RoadGraphRouter.route(roadWays, startLat, startLon, endLat, endLon, vehicleMode, fast);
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

        if (candidates.size() > MAX_TILES) {
            Collections.sort(candidates, new Comparator<TileCandidate>() {
                @Override
                public int compare(TileCandidate a, TileCandidate b) {
                    return Double.compare(a.corridorDistMeters, b.corridorDistMeters);
                }
            });
        }

        int count = Math.min(MAX_TILES, candidates.size());
        List<Tile> selected = new ArrayList<Tile>(count);
        for (int i = 0; i < count; i++) {
            selected.add(candidates.get(i).tile);
        }
        return selected;
    }

    private static void extractRoadWays(List<Way> ways, List<RoadGraphRouter.RoadWay> out) {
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
            if (highway == null || highway.isEmpty()) {
                continue;
            }

            for (int p = 0; p < way.latLongs.length; p++) {
                LatLong[] ring = way.latLongs[p];
                if (ring == null || ring.length < 2) {
                    continue;
                }
                double[] pairs = new double[ring.length * 2];
                for (int k = 0; k < ring.length; k++) {
                    LatLong pt = ring[k];
                    pairs[k * 2] = pt.latitude;
                    pairs[k * 2 + 1] = pt.longitude;
                }
                out.add(new RoadGraphRouter.RoadWay(pairs, highway, name, oneway, access, foot, bicycle));
            }
        }
    }

    private static int clampTile(int tile, int maxTile) {
        if (tile < 0) {
            return 0;
        }
        return tile > maxTile ? maxTile : tile;
    }
}
