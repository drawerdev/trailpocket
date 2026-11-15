// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.search;

import android.content.Context;
import android.os.CancellationSignal;

import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.Tag;
import org.mapsforge.core.model.Tile;
import org.mapsforge.core.util.MercatorProjection;
import org.mapsforge.map.datastore.MapDataStore;
import org.mapsforge.map.datastore.MapReadResult;
import org.mapsforge.map.datastore.PointOfInterest;
import org.mapsforge.map.datastore.Way;
import org.mapsforge.map.reader.MapFile;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.OsmPoiFormatter;
import io.github.drawerdev.pathpocket.core.SearchScorer;
import io.github.drawerdev.pathpocket.core.SpotlightProfile;
import io.github.drawerdev.pathpocket.data.AppPrefs;
import io.github.drawerdev.pathpocket.data.StorageLocator;

/**
 * Inspects vector {@code .map} tiles via Mapsforge {@link MapDataStore} for single-tap feature inspection,
 * long-press nearest landmark naming, and fallback search when no {@code .poi} database is installed.
 */
public final class MapFileSearcher {

    private static final int DEFAULT_TILE_SIZE = 256;

    public static final class TapMatch {
        public final String name;
        public final String category;
        public final String badges;
        public final double lat;
        public final double lon;
        public final double distanceMeters;
        public final boolean isPoi;

        public TapMatch(
                String name,
                String category,
                String badges,
                double lat,
                double lon,
                double distanceMeters,
                boolean isPoi) {
            this.name = name != null ? name : "";
            this.category = category != null ? category : "";
            this.badges = badges != null ? badges : "";
            this.lat = lat;
            this.lon = lon;
            this.distanceMeters = distanceMeters;
            this.isPoi = isPoi;
        }
    }

    private MapFileSearcher() {
    }

    public static TapMatch inspectNearTap(
            MapDataStore store,
            int tileSize,
            double tapLat,
            double tapLon,
            double hitRadiusMeters,
            boolean preferJapanese) {
        if (store == null || hitRadiusMeters <= 0.0) {
            return null;
        }
        int safeTileSize = tileSize > 0 ? tileSize : DEFAULT_TILE_SIZE;
        byte zoom = 15;
        double latPad = hitRadiusMeters / 111000.0;
        double lonPad = hitRadiusMeters / Math.max(10000.0, 111000.0 * Math.cos(Math.toRadians(tapLat)));
        int maxTile = Tile.getMaxTileNumber(zoom);

        int xMin = clampTile(MercatorProjection.longitudeToTileX(tapLon - lonPad, zoom), maxTile);
        int xMax = clampTile(MercatorProjection.longitudeToTileX(tapLon + lonPad, zoom), maxTile);
        int yMin = clampTile(MercatorProjection.latitudeToTileY(tapLat + latPad, zoom), maxTile);
        int yMax = clampTile(MercatorProjection.latitudeToTileY(tapLat - latPad, zoom), maxTile);

        Tile ul = new Tile(xMin, yMin, zoom, safeTileSize);
        Tile lr = new Tile(xMax, yMax, zoom, safeTileSize);

        TapMatch bestPoi = null;
        TapMatch bestWay = null;

        try {
            MapReadResult poiRes = store.readPoiData(ul, lr);
            if (poiRes != null && poiRes.pois != null) {
                for (int i = 0; i < poiRes.pois.size(); i++) {
                    PointOfInterest poi = poiRes.pois.get(i);
                    if (poi == null || poi.position == null) {
                        continue;
                    }
                    double d = GeoMath.haversineMeters(
                            tapLat, tapLon, poi.position.latitude, poi.position.longitude);
                    if (Double.isNaN(d) || d > hitRadiusMeters) {
                        continue;
                    }
                    Map<String, String> tags = toTagMap(poi.tags);
                    OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(
                            tags, null, "", preferJapanese);
                    if (summary.displayName.isEmpty()) {
                        continue;
                    }
                    if (bestPoi == null || d < bestPoi.distanceMeters) {
                        bestPoi = new TapMatch(
                                summary.displayName,
                                summary.localizedCategory,
                                summary.badges,
                                poi.position.latitude,
                                poi.position.longitude,
                                d,
                                true
                        );
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        if (bestPoi != null && bestPoi.distanceMeters <= Math.min(20.0, hitRadiusMeters * 0.6)) {
            return bestPoi;
        }

        try {
            MapReadResult namedRes = store.readNamedItems(ul, lr);
            if (namedRes != null) {
                if (namedRes.pois != null) {
                    for (int i = 0; i < namedRes.pois.size(); i++) {
                        PointOfInterest poi = namedRes.pois.get(i);
                        if (poi == null || poi.position == null) {
                            continue;
                        }
                        double d = GeoMath.haversineMeters(
                                tapLat, tapLon, poi.position.latitude, poi.position.longitude);
                        if (Double.isNaN(d) || d > hitRadiusMeters) {
                            continue;
                        }
                        Map<String, String> tags = toTagMap(poi.tags);
                        OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(
                                tags, null, "", preferJapanese);
                        if (summary.displayName.isEmpty()) {
                            continue;
                        }
                        if (bestPoi == null || d < bestPoi.distanceMeters) {
                            bestPoi = new TapMatch(
                                    summary.displayName,
                                    summary.localizedCategory,
                                    summary.badges,
                                    poi.position.latitude,
                                    poi.position.longitude,
                                    d,
                                    true
                            );
                        }
                    }
                }
                if (namedRes.ways != null) {
                    for (int i = 0; i < namedRes.ways.size(); i++) {
                        Way way = namedRes.ways.get(i);
                        if (way == null || way.latLongs == null) {
                            continue;
                        }
                        Map<String, String> tags = toTagMap(way.tags);
                        OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(
                                tags, null, "", preferJapanese);
                        if (summary.displayName.isEmpty()) {
                            continue;
                        }
                        double d = distanceToWayMeters(tapLat, tapLon, way);
                        if (Double.isNaN(d) || d > hitRadiusMeters) {
                            continue;
                        }
                        double anchorLat = way.labelPosition != null ? way.labelPosition.latitude : tapLat;
                        double anchorLon = way.labelPosition != null ? way.labelPosition.longitude : tapLon;
                        if (isLinearStreet(tags) || GeoMath.haversineMeters(tapLat, tapLon, anchorLat, anchorLon) > hitRadiusMeters * 1.5) {
                            anchorLat = tapLat;
                            anchorLon = tapLon;
                        }
                        if (bestWay == null || d < bestWay.distanceMeters) {
                            bestWay = new TapMatch(
                                    summary.displayName,
                                    summary.localizedCategory,
                                    summary.badges,
                                    anchorLat,
                                    anchorLon,
                                    d,
                                    false
                            );
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        if (bestPoi != null) {
            return bestPoi;
        }
        return bestWay;
    }

    private static int maxTileRadiusForTier(boolean hasQuery, int radiusTier) {
        if (hasQuery) {
            return 4;
        }
        if (radiusTier == 0) {
            return 3;
        }
        if (radiusTier == 1) {
            return 6;
        }
        if (radiusTier >= 2) {
            return 10;
        }
        return 3;
    }

    public static double computeSearchRadiusMeters(double centerLat, int radiusTier) {
        int maxRad = maxTileRadiusForTier(false, radiusTier);
        double cosLat = Math.max(0.2, Math.cos(Math.toRadians(centerLat)));
        double tileWidthMeters = (40075016.686 * cosLat) / (1 << 14);
        return (maxRad + 0.5) * tileWidthMeters;
    }

    public static List<SearchScorer.Candidate> searchFallback(
            Context context,
            String query,
            String categoryKey,
            double centerLat,
            double centerLon,
            int limit,
            CancellationSignal cancellationSignal) {
        return searchFallback(context, query, categoryKey, centerLat, centerLon, limit, -1, cancellationSignal);
    }

    public static List<SearchScorer.Candidate> searchFallback(
            Context context,
            String query,
            String categoryKey,
            double centerLat,
            double centerLon,
            int limit,
            int radiusTier,
            CancellationSignal cancellationSignal) {
        List<File> mapFiles = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_MAPS, ".map");
        if (mapFiles.isEmpty()) {
            return new ArrayList<SearchScorer.Candidate>();
        }

        boolean preferJapanese = "ja".equals(Locale.getDefault().getLanguage());
        String trimmedQuery = query == null ? "" : query.trim();
        String catKey = (categoryKey != null && !categoryKey.trim().isEmpty()) ? categoryKey.trim() : null;
        boolean hasQuery = !trimmedQuery.isEmpty();
        String profile = SpotlightProfile.resolveEffectiveProfile(
                AppPrefs.getSpotlightProfile(context), centerLat, centerLon, preferJapanese);

        List<SearchScorer.Candidate> raw = new ArrayList<SearchScorer.Candidate>();
        Set<String> dedupe = new HashSet<String>();
        byte zoom = 14;
        int maxTile = Tile.getMaxTileNumber(zoom);
        int centerTileX = clampTile(MercatorProjection.longitudeToTileX(centerLon, zoom), maxTile);
        int centerTileY = clampTile(MercatorProjection.latitudeToTileY(centerLat, zoom), maxTile);

        int maxRad = maxTileRadiusForTier(hasQuery, radiusTier);
        int stopThreshold = hasQuery ? Math.max(limit, 30) : Math.max(limit, 15);
        for (int fIdx = 0; fIdx < mapFiles.size(); fIdx++) {
            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                return new ArrayList<SearchScorer.Candidate>();
            }
            MapFile mapFile = null;
            try {
                mapFile = new MapFile(mapFiles.get(fIdx));
                for (int rad = 0; rad <= maxRad; rad++) {
                    if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                        return new ArrayList<SearchScorer.Candidate>();
                    }
                    int xMin = clampTile(centerTileX - rad, maxTile);
                    int xMax = clampTile(centerTileX + rad, maxTile);
                    int yMin = clampTile(centerTileY - rad, maxTile);
                    int yMax = clampTile(centerTileY + rad, maxTile);
                    for (int ty = yMin; ty <= yMax; ty++) {
                        for (int tx = xMin; tx <= xMax; tx++) {
                            if (Math.max(Math.abs(tx - centerTileX), Math.abs(ty - centerTileY)) != rad) {
                                continue;
                            }
                            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                                return new ArrayList<SearchScorer.Candidate>();
                            }
                            Tile tile = new Tile(tx, ty, zoom, DEFAULT_TILE_SIZE);
                            if (!mapFile.supportsTile(tile)) {
                                continue;
                            }
                            if (!hasQuery) {
                                MapReadResult poiOnly = mapFile.readPoiData(tile);
                                collectPois(poiOnly, catKey, profile, preferJapanese, dedupe, raw, cancellationSignal);
                            }
                            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                                return new ArrayList<SearchScorer.Candidate>();
                            }
                            if (hasQuery || !SpotlightProfile.CAT_TOILETS.equals(catKey)) {
                                MapReadResult named = mapFile.readNamedItems(tile);
                                collectPois(named, catKey, profile, preferJapanese, dedupe, raw, cancellationSignal);
                            }
                        }
                    }
                    if (rad >= 1 && raw.size() >= stopThreshold) {
                        break;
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
        return SearchScorer.rank(trimmedQuery, centerLat, centerLon, raw, limit);
    }

    private static void collectPois(
            MapReadResult res,
            String catKey,
            String profile,
            boolean preferJapanese,
            Set<String> dedupe,
            List<SearchScorer.Candidate> out,
            CancellationSignal cancellationSignal) {
        if (res == null) {
            return;
        }
        if (res.pois != null) {
            for (int i = 0; i < res.pois.size(); i++) {
                if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                    return;
                }
                PointOfInterest poi = res.pois.get(i);
                if (poi == null || poi.position == null) {
                    continue;
                }
                Map<String, String> tags = toTagMap(poi.tags);
                if (catKey != null && !OsmPoiFormatter.matchesCategory(tags, catKey, profile)) {
                    continue;
                }
                OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(
                        tags, catKey, "", preferJapanese);
                if (summary.displayName.isEmpty()) {
                    continue;
                }
                addDedupedCandidate(
                        out,
                        dedupe,
                        "map_p_",
                        summary,
                        poi.position.latitude,
                        poi.position.longitude
                );
            }
        }
        if (res.ways != null) {
            for (int i = 0; i < res.ways.size(); i++) {
                if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                    return;
                }
                Way way = res.ways.get(i);
                if (way == null || way.latLongs == null) {
                    continue;
                }
                Map<String, String> tags = toTagMap(way.tags);
                if (catKey != null && !OsmPoiFormatter.matchesCategory(tags, catKey, profile)) {
                    continue;
                }
                OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(
                        tags, catKey, "", preferJapanese);
                if (summary.displayName.isEmpty()) {
                    continue;
                }
                LatLong anchor = way.labelPosition != null ? way.labelPosition : firstWayPoint(way);
                if (anchor == null) {
                    continue;
                }
                addDedupedCandidate(
                        out,
                        dedupe,
                        "map_w_",
                        summary,
                        anchor.latitude,
                        anchor.longitude
                );
            }
        }
    }

    private static void addDedupedCandidate(
            List<SearchScorer.Candidate> out,
            Set<String> dedupe,
            String idPrefix,
            OsmPoiFormatter.PoiSummary summary,
            double lat,
            double lon) {
        String key = summary.displayName + "@" + Math.round(lat * 1e4) + "," + Math.round(lon * 1e4);
        if (!dedupe.add(key)) {
            return;
        }
        out.add(new SearchScorer.Candidate(
                idPrefix + out.size(),
                summary.displayName,
                summary.localizedCategory,
                lat,
                lon,
                false,
                summary.badges,
                summary.priorityBias
        ));
    }

    private static Map<String, String> toTagMap(List<Tag> tags) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        if (tags != null) {
            for (int i = 0; i < tags.size(); i++) {
                Tag t = tags.get(i);
                if (t != null && t.key != null && t.value != null && !map.containsKey(t.key)) {
                    map.put(t.key, t.value);
                }
            }
        }
        return map;
    }

    private static double distanceToWayMeters(double tapLat, double tapLon, Way way) {
        if (way.latLongs == null || way.latLongs.length == 0) {
            return Double.POSITIVE_INFINITY;
        }
        double minDist = Double.POSITIVE_INFINITY;
        for (int p = 0; p < way.latLongs.length; p++) {
            LatLong[] ring = way.latLongs[p];
            if (ring == null || ring.length == 0) {
                continue;
            }
            if (ring.length == 1) {
                double d = GeoMath.haversineMeters(tapLat, tapLon, ring[0].latitude, ring[0].longitude);
                if (d < minDist) {
                    minDist = d;
                }
                continue;
            }
            for (int i = 1; i < ring.length; i++) {
                double d = GeoMath.distanceToSegmentMeters(
                        tapLat, tapLon,
                        ring[i - 1].latitude, ring[i - 1].longitude,
                        ring[i].latitude, ring[i].longitude
                );
                if (!Double.isNaN(d) && d < minDist) {
                    minDist = d;
                }
            }
        }
        if (way.labelPosition != null) {
            double labelD = GeoMath.haversineMeters(
                    tapLat, tapLon, way.labelPosition.latitude, way.labelPosition.longitude);
            if (!Double.isNaN(labelD) && labelD < minDist) {
                minDist = labelD;
            }
        }
        return minDist;
    }

    private static boolean isLinearStreet(Map<String, String> tags) {
        String highway = tags.get("highway");
        return highway != null && !highway.isEmpty() && !"bus_stop".equals(highway);
    }

    private static LatLong firstWayPoint(Way way) {
        if (way.latLongs != null && way.latLongs.length > 0 && way.latLongs[0] != null && way.latLongs[0].length > 0) {
            return way.latLongs[0][0];
        }
        return null;
    }

    private static int clampTile(int tile, int maxTile) {
        if (tile < 0) {
            return 0;
        }
        return tile > maxTile ? maxTile : tile;
    }
}
