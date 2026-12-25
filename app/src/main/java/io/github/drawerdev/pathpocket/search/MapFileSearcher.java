// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.search;

import android.content.Context;
import android.os.CancellationSignal;

import org.mapsforge.core.model.BoundingBox;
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

import io.github.drawerdev.pathpocket.core.PlainNameMapFile;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.MapTapPolicy;
import io.github.drawerdev.pathpocket.core.OsmPoiFormatter;
import io.github.drawerdev.pathpocket.core.SearchArea;
import io.github.drawerdev.pathpocket.core.SearchCollector;
import io.github.drawerdev.pathpocket.core.SearchScorer;
import io.github.drawerdev.pathpocket.core.SpotlightProfile;
import io.github.drawerdev.pathpocket.core.TagSieve;
import io.github.drawerdev.pathpocket.data.AppPrefs;
import io.github.drawerdev.pathpocket.data.StorageLocator;

/**
 * Inspects vector {@code .map} tiles via Mapsforge {@link MapDataStore} for single-tap feature inspection,
 * long-press nearest landmark naming, and fallback search when no {@code .poi} database is installed.
 */
public final class MapFileSearcher {

    private static final int DEFAULT_TILE_SIZE = 256;
    private static final byte BASE_ZOOM = 14;
    private static final byte BLOCK_ZOOM = 12;
    /** Points with a high zoom-appear (toilets, stops, shops) are only returned at this zoom. */
    private static final byte DETAIL_ZOOM = 17;
    private static final int NEAR_RINGS = 2;
    private static final int RINGS_PER_UPDATE = 3;
    private static final int NEAR_AREA_RADIUS = 1;
    private static final int AREA_TILE_RADIUS = 4;

    public static final class TapMatch {
        public final String name;
        public final String category;
        public final String badges;
        public final double lat;
        public final double lon;
        public final double distanceMeters;
        public final boolean isPoi;
        /** The place's own name where another one is shown, else "". */
        public final String originalName;

        public TapMatch(
                String name,
                String category,
                String badges,
                double lat,
                double lon,
                double distanceMeters,
                boolean isPoi,
                String originalName) {
            this.originalName = originalName != null ? originalName : "";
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

    /**
     * What a single tap selects: a point drawn at this zoom, or else an area whose name label is
     * under the finger. Lines such as roads, rivers and borders are never selected.
     */
    public static TapMatch selectAtTap(
            MapDataStore store,
            int tileSize,
            double tapLat,
            double tapLon,
            double hitRadiusMeters,
            int mapZoom,
            boolean preferJapanese) {
        PlainNameMapFile.setRawNames(true);
        try {
            return readAtTap(
                    store, tileSize, tapLat, tapLon, hitRadiusMeters, mapZoom, preferJapanese);
        } finally {
            PlainNameMapFile.setRawNames(false);
        }
    }

    private static TapMatch readAtTap(
            MapDataStore store,
            int tileSize,
            double tapLat,
            double tapLon,
            double hitRadiusMeters,
            int mapZoom,
            boolean preferJapanese) {
        if (store == null || hitRadiusMeters <= 0.0) {
            return null;
        }
        int safeTileSize = tileSize > 0 ? tileSize : DEFAULT_TILE_SIZE;
        byte zoom = MapTapPolicy.queryZoom(mapZoom);
        double latPad = hitRadiusMeters / 111000.0;
        double lonPad = hitRadiusMeters / Math.max(10000.0, 111000.0 * Math.cos(Math.toRadians(tapLat)));
        Tile ul = new Tile(tileX(tapLon - lonPad, zoom), tileY(tapLat + latPad, zoom), zoom, safeTileSize);
        Tile lr = new Tile(tileX(tapLon + lonPad, zoom), tileY(tapLat - latPad, zoom), zoom, safeTileSize);

        TapMatch best = null;
        try {
            MapReadResult res = store.readPoiData(ul, lr);
            for (int i = 0; res != null && res.pois != null && i < res.pois.size(); i++) {
                PointOfInterest poi = res.pois.get(i);
                if (poi == null || poi.position == null) {
                    continue;
                }
                double d = GeoMath.haversineMeters(
                        tapLat, tapLon, poi.position.latitude, poi.position.longitude);
                if (d <= hitRadiusMeters && (best == null || d < best.distanceMeters)) {
                    OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(
                            toTagMap(poi.tags), null, "", preferJapanese);
                    if (!summary.displayName.isEmpty()) {
                        best = new TapMatch(summary.displayName, summary.localizedCategory,
                                summary.badges, poi.position.latitude, poi.position.longitude, d, true, summary.originalName);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (best != null) {
            return best;
        }
        try {
            MapReadResult res = store.readNamedItems(ul, lr);
            for (int i = 0; res != null && res.ways != null && i < res.ways.size(); i++) {
                Way way = res.ways.get(i);
                if (way == null || way.latLongs == null) {
                    continue;
                }
                Map<String, String> tags = toTagMap(way.tags);
                if (!MapTapPolicy.isArea(tags, isClosed(way))) {
                    continue;
                }
                LatLong label = way.labelPosition != null ? way.labelPosition : outerCenter(way);
                double d = GeoMath.haversineMeters(tapLat, tapLon, label.latitude, label.longitude);
                if (d <= hitRadiusMeters && (best == null || d < best.distanceMeters)) {
                    OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(
                            tags, null, "", preferJapanese);
                    if (!summary.displayName.isEmpty() && !summary.synthesizedName) {
                        best = new TapMatch(summary.displayName, summary.localizedCategory,
                                summary.badges, label.latitude, label.longitude, d, true, summary.originalName);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return best;
    }

    private static boolean isClosed(Way way) {
        LatLong[][] rings = way.latLongs;
        return rings.length > 0 && rings[0] != null && rings[0].length > 3
                && rings[0][0].equals(rings[0][rings[0].length - 1]);
    }

    /** Where the map draws the name of an area that has no stored label position. */
    private static LatLong outerCenter(Way way) {
        LatLong[] ring = way.latLongs[0];
        double minLat = ring[0].latitude;
        double maxLat = minLat;
        double minLon = ring[0].longitude;
        double maxLon = minLon;
        for (int i = 1; i < ring.length; i++) {
            minLat = Math.min(minLat, ring[i].latitude);
            maxLat = Math.max(maxLat, ring[i].latitude);
            minLon = Math.min(minLon, ring[i].longitude);
            maxLon = Math.max(maxLon, ring[i].longitude);
        }
        return new LatLong((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0);
    }

    public static TapMatch inspectNearTap(
            MapDataStore store,
            int tileSize,
            double tapLat,
            double tapLon,
            double hitRadiusMeters,
            boolean preferJapanese) {
        PlainNameMapFile.setRawNames(true);
        try {
            return readNearTap(
                    store, tileSize, tapLat, tapLon, hitRadiusMeters, preferJapanese);
        } finally {
            PlainNameMapFile.setRawNames(false);
        }
    }

    private static TapMatch readNearTap(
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
                                true,
                                summary.originalName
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
                                    true,
                                    summary.originalName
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
                                    false,
                                    summary.originalName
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

    private static int maxTileRadiusForTier(int radiusTier) {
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
        int maxRad = maxTileRadiusForTier(radiusTier);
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
        PlainNameMapFile.setRawNames(true);
        try {
            return readFallback(
                    context, query, categoryKey, centerLat, centerLon, limit, radiusTier, cancellationSignal);
        } finally {
            PlainNameMapFile.setRawNames(false);
        }
    }

    private static List<SearchScorer.Candidate> readFallback(
            Context context,
            String query,
            String categoryKey,
            double centerLat,
            double centerLon,
            int limit,
            int radiusTier,
            CancellationSignal cancellationSignal) {
        if (query != null && !query.trim().isEmpty()) {
            return searchByWord(context, query.trim(), categoryKey, centerLat, centerLon, limit,
                    cancellationSignal, null);
        }
        List<File> mapFiles = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_MAPS, ".map");
        if (mapFiles.isEmpty()) {
            return new ArrayList<SearchScorer.Candidate>();
        }

        boolean preferJapanese = "ja".equals(Locale.getDefault().getLanguage());
        String catKey = (categoryKey != null && !categoryKey.trim().isEmpty()) ? categoryKey.trim() : null;
        String profile = SpotlightProfile.resolveEffectiveProfile(
                AppPrefs.getSpotlightProfile(context), centerLat, centerLon, preferJapanese);

        List<SearchScorer.Candidate> raw = new ArrayList<SearchScorer.Candidate>();
        Set<String> dedupe = new HashSet<String>();
        byte zoom = 14;
        int maxTile = Tile.getMaxTileNumber(zoom);
        int centerTileX = clampTile(MercatorProjection.longitudeToTileX(centerLon, zoom), maxTile);
        int centerTileY = clampTile(MercatorProjection.latitudeToTileY(centerLat, zoom), maxTile);

        int maxRad = maxTileRadiusForTier(radiusTier);
        int stopThreshold = Math.max(limit, 15);
        for (int fIdx = 0; fIdx < mapFiles.size(); fIdx++) {
            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                return new ArrayList<SearchScorer.Candidate>();
            }
            MapFile mapFile = null;
            try {
                mapFile = new PlainNameMapFile(mapFiles.get(fIdx));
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
                            // With a category the points are read in detail; the unfiltered
                            // nearby list keeps to what the base zoom returns.
                            MapReadResult poiOnly = catKey != null
                                    ? mapFile.readPoiData(detailCorner(tx, ty, false), detailCorner(tx, ty, true))
                                    : mapFile.readPoiData(tile);
                            collectPois(poiOnly, catKey, profile, preferJapanese, dedupe, raw, cancellationSignal);
                            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                                return new ArrayList<SearchScorer.Candidate>();
                            }
                            MapReadResult named = mapFile.readNamedItems(tile);
                            collectPois(named, catKey, profile, preferJapanese, dedupe, raw, cancellationSignal);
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
        return SearchScorer.rank("", centerLat, centerLon, raw, limit);
    }

    /** The first or last zoom 17 tile inside a zoom 14 tile. */
    private static Tile detailCorner(int tx, int ty, boolean last) {
        int shift = DETAIL_ZOOM - BASE_ZOOM;
        int add = last ? (1 << shift) - 1 : 0;
        return new Tile((tx << shift) + add, (ty << shift) + add, DETAIL_ZOOM, DEFAULT_TILE_SIZE);
    }

    /** State of one word search. */
    private static final class WordSearch {
        String query;
        String catKey;
        String profile;
        boolean preferJapanese;
        double centerLat;
        double centerLon;
        int limit;
        CancellationSignal signal;
        SearchCoordinator.ProgressListener listener;
        SearchScorer.Query prepared;
        TagSieve sieve;
        int areaMatches;
        SearchCollector collector;
        final Set<String> dedupe = new HashSet<String>();
        int nextId;
        int published;

        boolean canceled() {
            return signal != null && signal.isCanceled();
        }

        List<SearchScorer.Candidate> ranked() {
            return SearchScorer.rank(query, centerLat, centerLon, collector.items(), limit);
        }

        void publish() {
            if (listener != null && !canceled() && collector.size() > published) {
                published = collector.size();
                listener.onPartial(ranked());
            }
        }

        /** Keeps the place if it matches; returns whether it did and is not a road. */
        boolean offer(List<Tag> rawTags, LatLong at, boolean way) {
            if (!sieve.passes(rawTags)) {
                return false;
            }
            Map<String, String> tags = toTagMap(rawTags);
            boolean road = way && MapTapPolicy.isRoad(tags);
            if (catKey != null && !OsmPoiFormatter.matchesCategory(tags, catKey, profile)) {
                return false;
            }
            OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(
                    tags, catKey, "", preferJapanese);
            if (summary.displayName.isEmpty()) {
                return false;
            }
            SearchScorer.Candidate candidate = new SearchScorer.Candidate(
                    "map_" + (nextId++), summary.displayName, summary.localizedCategory,
                    at.latitude, at.longitude, false, summary.badges, summary.priorityBias,
                    road ? SearchScorer.KIND_ROAD : SpotlightProfile.placeKind(tags),
                    summary.originalName);
            int tier = prepared.tier(candidate);
            if (tier == SearchScorer.TIER_NO_MATCH || !dedupe.add(dedupeKey(summary, at.latitude, at.longitude))) {
                return false;
            }
            collector.add(candidate, tier);
            return !road;
        }
    }

    /**
     * Searches the map files for a word: nearby points first, then the closest areas and roads,
     * then points out to {@link SearchArea#MAX_RADIUS_METERS}, then areas a little farther. {@code listener} may be {@code null}.
     */
    static List<SearchScorer.Candidate> searchByWord(
            Context context,
            String query,
            String categoryKey,
            double centerLat,
            double centerLon,
            int limit,
            CancellationSignal cancellationSignal,
            SearchCoordinator.ProgressListener listener) {
        PlainNameMapFile.setRawNames(true);
        try {
            return readByWord(
                    context, query, categoryKey, centerLat, centerLon, limit, cancellationSignal, listener);
        } finally {
            PlainNameMapFile.setRawNames(false);
        }
    }

    private static List<SearchScorer.Candidate> readByWord(
            Context context,
            String query,
            String categoryKey,
            double centerLat,
            double centerLon,
            int limit,
            CancellationSignal cancellationSignal,
            SearchCoordinator.ProgressListener listener) {
        WordSearch search = new WordSearch();
        search.query = query;
        search.catKey = (categoryKey != null && !categoryKey.trim().isEmpty()) ? categoryKey.trim() : null;
        search.preferJapanese = "ja".equals(Locale.getDefault().getLanguage());
        search.profile = SpotlightProfile.resolveEffectiveProfile(
                AppPrefs.getSpotlightProfile(context), centerLat, centerLon, search.preferJapanese);
        search.centerLat = centerLat;
        search.centerLon = centerLon;
        search.limit = limit;
        search.signal = cancellationSignal;
        search.listener = listener;
        search.prepared = new SearchScorer.Query(query);
        search.collector = new SearchCollector(centerLat, centerLon);
        search.sieve = new TagSieve(query, search.catKey, search.preferJapanese);

        List<MapFile> maps = new ArrayList<MapFile>();
        try {
            List<File> files = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_MAPS, ".map");
            for (int i = 0; i < files.size(); i++) {
                try {
                    maps.add(new PlainNameMapFile(files.get(i)));
                } catch (Throwable ignored) {
                }
            }
            int maxRing = SearchArea.maxRing(centerLat);
            for (int ring = 0; ring <= NEAR_RINGS; ring++) {
                readPointRing(search, maps, ring);
                search.publish();
            }
            readAreas(search, maps, 0, NEAR_AREA_RADIUS);
            search.publish();
            for (int ring = NEAR_RINGS + 1; ring <= maxRing && !search.canceled(); ring++) {
                readPointRing(search, maps, ring);
                if ((ring - NEAR_RINGS) % RINGS_PER_UPDATE == 0) {
                    search.publish();
                }
            }
            search.publish();
            readAreas(search, maps, NEAR_AREA_RADIUS + 1, AREA_TILE_RADIUS);
        } finally {
            for (int i = 0; i < maps.size(); i++) {
                try {
                    maps.get(i).close();
                } catch (Throwable ignored) {
                }
            }
        }
        return search.canceled() ? new ArrayList<SearchScorer.Candidate>() : search.ranked();
    }

    private static void readPointRing(WordSearch search, List<MapFile> maps, int ring) {
        for (int m = 0; m < maps.size(); m++) {
            try {
                MapFile map = maps.get(m);
                BoundingBox box = map.boundingBox();
                List<int[]> blocks = SearchArea.ringBlocks(
                        tileX(search.centerLon, BLOCK_ZOOM), tileY(search.centerLat, BLOCK_ZOOM), ring,
                        tileX(box.minLongitude, BLOCK_ZOOM), tileX(box.maxLongitude, BLOCK_ZOOM),
                        tileY(box.maxLatitude, BLOCK_ZOOM), tileY(box.minLatitude, BLOCK_ZOOM));
                for (int b = 0; b < blocks.size(); b++) {
                    if (search.canceled()) {
                        return;
                    }
                    int[] t = SearchArea.detailTiles(blocks.get(b)[0], blocks.get(b)[1]);
                    MapReadResult res = map.readPoiData(
                            new Tile(t[0], t[1], DETAIL_ZOOM, DEFAULT_TILE_SIZE),
                            new Tile(t[2], t[3], DETAIL_ZOOM, DEFAULT_TILE_SIZE));
                    for (int i = 0; res != null && res.pois != null && i < res.pois.size(); i++) {
                        PointOfInterest poi = res.pois.get(i);
                        if (poi != null && poi.position != null) {
                            search.offer(poi.tags, poi.position, false);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Areas and roads are slow to read, so only the nearby tiles. Beyond the first ones, only
     * until enough have matched.
     */
    private static void readAreas(WordSearch search, List<MapFile> maps, int fromRad, int toRad) {
        int maxTile = Tile.getMaxTileNumber(BASE_ZOOM);
        int centerX = tileX(search.centerLon, BASE_ZOOM);
        int centerY = tileY(search.centerLat, BASE_ZOOM);
        for (int rad = fromRad; rad <= toRad && (rad < 2 || search.areaMatches < search.limit); rad++) {
            List<int[]> tiles = SearchArea.ringBlocks(centerX, centerY, rad, 0, maxTile, 0, maxTile);
            for (int m = 0; m < maps.size(); m++) {
                try {
                    MapFile map = maps.get(m);
                    for (int i = 0; i < tiles.size(); i++) {
                        if (search.canceled()) {
                            return;
                        }
                        Tile tile = new Tile(tiles.get(i)[0], tiles.get(i)[1], BASE_ZOOM, DEFAULT_TILE_SIZE);
                        if (!map.supportsTile(tile)) {
                            continue;
                        }
                        MapReadResult res = map.readNamedItems(tile);
                        for (int w = 0; res != null && res.ways != null && w < res.ways.size(); w++) {
                            Way way = res.ways.get(w);
                            if (way == null || way.latLongs == null) {
                                continue;
                            }
                            LatLong anchor = way.labelPosition != null ? way.labelPosition : firstWayPoint(way);
                            if (anchor != null && search.offer(way.tags, anchor, true)) {
                                search.areaMatches++;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String dedupeKey(OsmPoiFormatter.PoiSummary summary, double lat, double lon) {
        return summary.displayName + "@" + Math.round(lat * 1e4) + "," + Math.round(lon * 1e4);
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
                        SpotlightProfile.placeKind(tags),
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
                        SpotlightProfile.placeKind(tags),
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
            int kind,
            double lat,
            double lon) {
        if (!dedupe.add(dedupeKey(summary, lat, lon))) {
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
                summary.priorityBias,
                kind,
                summary.originalName
        ));
    }

    /** Reads with the names as stored, so that the original one is at hand. */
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
        String stored = map.get("name");
        if (stored != null && (stored.indexOf('\r') >= 0 || stored.indexOf('\b') >= 0)) {
            String shown = PlainNameMapFile.localizedName(
                    stored, Locale.getDefault().getLanguage());
            String original = PlainNameMapFile.originalName(stored);
            map.put("name", shown);
            if (!original.equals(shown)) {
                map.put(OsmPoiFormatter.ORIGINAL_NAME, original);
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

    private static int tileX(double lon, byte zoom) {
        return clampTile(MercatorProjection.longitudeToTileX(
                Math.max(-180.0, Math.min(180.0, lon)), zoom), Tile.getMaxTileNumber(zoom));
    }

    private static int tileY(double lat, byte zoom) {
        return clampTile(MercatorProjection.latitudeToTileY(
                Math.max(-85.0, Math.min(85.0, lat)), zoom), Tile.getMaxTileNumber(zoom));
    }

    private static int clampTile(int tile, int maxTile) {
        if (tile < 0) {
            return 0;
        }
        return tile > maxTile ? maxTile : tile;
    }
}
