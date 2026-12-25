// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.map;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;

import org.mapsforge.core.graphics.Align;
import org.mapsforge.core.graphics.Cap;
import org.mapsforge.core.graphics.FontFamily;
import org.mapsforge.core.graphics.FontStyle;
import org.mapsforge.core.graphics.Color;
import org.mapsforge.core.graphics.Join;
import org.mapsforge.core.graphics.Path;
import org.mapsforge.core.graphics.Style;
import org.mapsforge.core.graphics.TileBitmap;
import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.core.model.Dimension;
import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.Point;
import org.mapsforge.core.model.Rectangle;
import org.mapsforge.core.model.Rotation;
import org.mapsforge.core.model.Tile;
import org.mapsforge.core.util.LatLongUtils;
import org.mapsforge.core.util.MercatorProjection;
import org.mapsforge.core.util.Parameters;
import org.mapsforge.map.android.graphics.AndroidBitmap;
import org.mapsforge.map.android.graphics.AndroidGraphicFactory;
import org.mapsforge.map.android.util.AndroidUtil;
import org.mapsforge.map.android.view.MapView;
import org.mapsforge.map.datastore.MapDataStore;
import org.mapsforge.map.datastore.MultiMapDataStore;
import org.mapsforge.map.layer.Layer;
import org.mapsforge.map.layer.Layers;
import org.mapsforge.map.layer.TilePosition;
import org.mapsforge.map.layer.cache.InMemoryTileCache;
import org.mapsforge.map.layer.cache.TileCache;
import org.mapsforge.map.layer.labels.LabelLayer;
import org.mapsforge.map.layer.overlay.Marker;
import org.mapsforge.map.layer.overlay.Polyline;
import org.mapsforge.map.layer.renderer.RendererJob;
import org.mapsforge.map.layer.renderer.TileRendererLayer;
import org.mapsforge.map.reader.MapFile;
import org.mapsforge.map.scalebar.MapScaleBar;
import org.mapsforge.map.scalebar.DefaultMapScaleBar;
import org.mapsforge.map.scalebar.ImperialUnitAdapter;
import org.mapsforge.map.scalebar.MetricUnitAdapter;
import org.mapsforge.map.util.LayerUtil;
import org.mapsforge.map.view.InputListener;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.drawerdev.pathpocket.core.PlainNameMapFile;
import io.github.drawerdev.pathpocket.core.BookmarkItem;
import io.github.drawerdev.pathpocket.core.GeoMath;
import io.github.drawerdev.pathpocket.core.MapTapPolicy;
import io.github.drawerdev.pathpocket.core.SearchScorer;
import io.github.drawerdev.pathpocket.data.AppPrefs;
import io.github.drawerdev.pathpocket.data.StorageLocator;
import io.github.drawerdev.pathpocket.search.MapFileSearcher;

public final class MapCanvasController {
    public interface OnMapLongPressListener {
        void onMapLongPress(double lat, double lon);
    }

    public interface OnMapTapListener {
        void onSpotlightPinTapped(SearchScorer.Candidate candidate);
        void onMapTapped(double lat, double lon, MapFileSearcher.TapMatch match);
    }

    public interface OnNearestLabelListener {
        void onNearestLabelResolved(double lat, double lon, MapFileSearcher.TapMatch match);
    }

    private static final String TILE_CACHE_PREFIX = "pathpocket_tiles";

    private final Context context;
    private final MapView mapView;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mapQueryExecutor = Executors.newSingleThreadExecutor();
    private final Object dataStoreLock = new Object();
    private InMemoryTileCache inMemoryTileCache;
    private TileCache tileCache;
    private TileRendererLayer tileRendererLayer;
    private LabelLayer labelLayer;
    private MapDataStore dataStore;
    private final List<Polyline> routePolylines = new ArrayList<Polyline>();
    private final List<Marker> spotlightMarkers = new ArrayList<Marker>();
    private final List<SearchScorer.Candidate> spotlightCandidates = new ArrayList<SearchScorer.Candidate>();
    private final Map<String, org.mapsforge.core.graphics.Bitmap> spotlightBitmapCache =
            new HashMap<String, org.mapsforge.core.graphics.Bitmap>();
    private String spotlightCategoryKey;
    private SpotlightScopeLayer spotlightScopeLayer;
    private Polyline trackPolyline;
    private int trackPointCount;
    private LocationMarkerLayer myLocationLayer;
    private boolean pendingMyLocationStale;
    private boolean pendingMyLocationManual;
    private String pendingMyLocationBadge = "";
    private Marker pinMarker;
    private org.mapsforge.core.graphics.Bitmap pinBitmap;
    private String themeMode = AppPrefs.THEME_LIGHT;
    private String loadedMapsSignature = "";
    private int loadedMapCount;
    private Runnable onUserMapMoveListener;
    private OnMapTapListener onMapTapListener;
    private InputListener inputListener;
    private final AtomicInteger tapQuerySeq = new AtomicInteger(0);
    private volatile boolean destroyed;

    public MapCanvasController(Context context, MapView mapView) {
        this.context = context.getApplicationContext();
        this.mapView = mapView;
    }

    public static void configureMapsforgeParameters(Context context) {
        int memClass = getMemoryClassMb(context);
        // Enable square frame buffer on >32MB devices so rotated maps cover diagonal corners without blank edges.
        Parameters.SQUARE_FRAME_BUFFER = memClass > 32;
        Parameters.ANTI_ALIASING = context == null || !AppPrefs.isEinkTheme(context);
        if (memClass <= LOW_MEMORY_CLASS_MB) {
            // Drawing one tile at a low zoom can hold 15 MB of map data on its way to the bitmap
            // (VFD 200, 48 MB heap: 25,000 ways and 157,000 points for one tile at zoom 8). Two
            // tiles at once ran out of memory (ISSUE-001), so these devices draw one at a time.
            Parameters.NUMBER_OF_THREADS = 1;
        } else {
            int cores = Runtime.getRuntime().availableProcessors();
            Parameters.NUMBER_OF_THREADS = Math.min(3, Math.max(2, cores / 2));
        }
    }

    /** At or below this heap limit, tiles are drawn one at a time and nothing is prefetched. */
    static final int LOW_MEMORY_CLASS_MB = 64;

    /**
     * Lowest zoom the map may be drawn at. Drawing one tile at zoom 7 to 10 can hold tens of MB
     * of map data (VFD 200 with a 48 MB heap and one drawing thread: up to 47 MB at zoom 8 over
     * Shikoku and at zoom 9 and 10 over Tokyo). The app asks for a large heap
     * (android:largeHeap, 128 MB on the VFD 200); where the heap it actually gets is still 64 MB
     * or less, the map stops at zoom 11 (about 20 km across a 320 px screen), where tiles stayed
     * below 30 MB.
     *
     * @param maxHeapMb Runtime.maxMemory() in MB: the heap this process may really use
     */
    static byte minZoomFor(long maxHeapMb) {
        return maxHeapMb <= LOW_MEMORY_CLASS_MB ? (byte) 11 : (byte) 3;
    }

    /**
     * How many tiles may be drawn ahead of need. Asking for more than the cache holds evicts tiles
     * that the next redraw asks for again, so the map would keep drawing while nobody touches it
     * (seen on a 1200x1920 tablet: three cores busy without end).
     */
    static int prefetchRoom(int cacheCapacity, int visibleTiles) {
        return Math.max(0, cacheCapacity - visibleTiles);
    }

    private static int getMemoryClassMb(Context context) {
        if (context == null) {
            return 128;
        }
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                return am.getMemoryClass();
            }
        } catch (Throwable ignored) {
        }
        return 128;
    }

    public void setOnUserMapMoveListener(Runnable listener) {
        this.onUserMapMoveListener = listener;
        if (inputListener == null) {
            inputListener = new InputListener() {
                @Override
                public void onMoveEvent() {
                    Runnable l = onUserMapMoveListener;
                    if (l != null) {
                        l.run();
                    }
                }

                @Override
                public void onZoomEvent() {
                }
            };
            mapView.addInputListener(inputListener);
        }
    }

    public void setOnMapTapListener(OnMapTapListener listener) {
        this.onMapTapListener = listener;
    }

    public void initialize(
            double lat,
            double lon,
            int zoom,
            String themeMode,
            final OnMapLongPressListener longPressListener) {
        this.themeMode = themeMode != null ? themeMode : AppPrefs.THEME_LIGHT;
        configureMapsforgeParameters(context);

        int memClass = getMemoryClassMb(context);
        mapView.setClickable(true);
        applyScaleBarUnit();
        mapView.getMapScaleBar().setVisible(true);
        mapView.getMapScaleBar().setScaleBarPosition(MapScaleBar.ScaleBarPosition.BOTTOM_CENTER);
        mapView.setBuiltInZoomControls(false);
        mapView.getModel().mapViewPosition.setZoomLevelMin(
                minZoomFor(Runtime.getRuntime().maxMemory() / (1024L * 1024L)));
        mapView.getModel().mapViewPosition.setZoomLevelMax((byte) 20);
        mapView.setCenter(new LatLong(lat, lon));
        mapView.setZoomLevel((byte) zoom);
        double overdraw = memClass <= 32 ? 1.02 : (memClass <= 64 ? 1.01 : 1.03);
        mapView.getModel().frameBufferModel.setOverdrawFactor(overdraw);

        createTileCacheForCurrentGeneration();
        cleanupStaleTileCacheDirsAsync(context.getCacheDir());
        List<File> mapFiles = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_MAPS, ".map");
        rebuildMapLayer(longPressListener, mapFiles, computeMapsSignature(mapFiles));
    }

    public void initialize(double lat, double lon, int zoom, boolean dark, final OnMapLongPressListener longPressListener) {
        initialize(lat, lon, zoom, dark ? AppPrefs.THEME_DARK : AppPrefs.THEME_LIGHT, longPressListener);
    }

    private void createTileCacheForCurrentGeneration() {
        int memClass = getMemoryClassMb(context);
        int tileSize = Math.max(256, mapView.getModel().displayModel.getTileSize());
        double overdraw = mapView.getModel().frameBufferModel.getOverdrawFactor();
        int minRequired = AndroidUtil.getMinimumCacheSize(context, tileSize, overdraw, 1.35f);

        long tileBytes = (long) tileSize * (long) tileSize * 2L; // RGB_565 = 2 bytes/pixel
        long budgetBytes;
        int minFloor;
        int maxCap;
        if (memClass <= 32) {
            budgetBytes = 3L * 1024L * 1024L;
            minFloor = 8;
            maxCap = 24;
        } else if (memClass <= 64) {
            budgetBytes = 14L * 1024L * 1024L;
            minFloor = 24;
            maxCap = 64;
        } else if (memClass <= 128) {
            budgetBytes = 28L * 1024L * 1024L;
            minFloor = 48;
            maxCap = 128;
        } else {
            budgetBytes = (long) Math.min(48, Math.round(memClass * 0.24f)) * 1024L * 1024L;
            minFloor = 84;
            maxCap = 168;
        }
        int budgetTiles = (int) (budgetBytes / Math.max(65536L, tileBytes));
        int targetTiles = Math.max(minFloor, Math.max(minRequired, budgetTiles));
        int inMemCap = Math.min(targetTiles, maxCap);

        InMemoryTileCache ram = new InMemoryTileCache(inMemCap);
        this.inMemoryTileCache = ram;
        this.tileCache = ram;
    }

    public int getLoadedMapCount() {
        return loadedMapCount;
    }

    public BoundingBox getLoadedBoundingBox() {
        synchronized (dataStoreLock) {
            if (dataStore == null) {
                return null;
            }
            return dataStore.boundingBox();
        }
    }

    public boolean isInsideLoadedMaps(double lat, double lon) {
        BoundingBox bb = getLoadedBoundingBox();
        return bb != null && bb.contains(lat, lon);
    }

    /**
     * Moves the camera to the loaded map's start position or center when there is no
     * prior position inside the loaded map bounds (e.g. first launch with a regional .map).
     */
    public boolean centerOnLoadedMapsIfNeeded(boolean hasCurrentCenter, double currentLat, double currentLon) {
        BoundingBox bb = getLoadedBoundingBox();
        if (bb == null) {
            return false;
        }
        if (hasCurrentCenter && bb.contains(currentLat, currentLon)) {
            return false;
        }
        LatLong target;
        Byte startZoom;
        synchronized (dataStoreLock) {
            if (dataStore == null) {
                return false;
            }
            target = dataStore.startPosition();
            startZoom = dataStore.startZoomLevel();
        }
        if (target == null) {
            target = bb.getCenterPoint();
        }
        int zoom = startZoom != null ? startZoom.intValue() : 12;
        if (zoom < 10) {
            zoom = 12;
        } else if (zoom > 16) {
            zoom = 16;
        }
        setCenterAndZoom(target.latitude, target.longitude, zoom);
        return true;
    }

    /** The scale bar follows the distance unit of the settings. */
    public void applyScaleBarUnit() {
        MapScaleBar bar = mapView.getMapScaleBar();
        if (bar instanceof DefaultMapScaleBar) {
            // The bar shows both; the chosen unit is the upper one.
            DefaultMapScaleBar both = (DefaultMapScaleBar) bar;
            boolean imperial = GeoMath.isImperial();
            both.setDistanceUnitAdapter(imperial ? ImperialUnitAdapter.INSTANCE : MetricUnitAdapter.INSTANCE);
            both.setSecondaryDistanceUnitAdapter(imperial ? MetricUnitAdapter.INSTANCE : ImperialUnitAdapter.INSTANCE);
            bar.redrawScaleBar();
        }
    }

    public void reloadMapsAndThemeIfNeeded(String newThemeMode, OnMapLongPressListener longPressListener) {
        String resolvedTheme = newThemeMode != null ? newThemeMode : AppPrefs.THEME_LIGHT;
        Parameters.ANTI_ALIASING = !AppPrefs.THEME_EINK.equals(resolvedTheme);
        List<File> mapFiles = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_MAPS, ".map");
        String currentSignature = computeMapsSignature(mapFiles);
        if (tileRendererLayer != null
                && resolvedTheme.equals(this.themeMode)
                && currentSignature.equals(this.loadedMapsSignature)) {
            return;
        }
        reloadMapsAndThemeInternal(resolvedTheme, longPressListener, mapFiles, currentSignature);
    }

    public void reloadMapsAndTheme(String newThemeMode, OnMapLongPressListener longPressListener) {
        String resolvedTheme = newThemeMode != null ? newThemeMode : AppPrefs.THEME_LIGHT;
        List<File> mapFiles = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_MAPS, ".map");
        reloadMapsAndThemeInternal(resolvedTheme, longPressListener, mapFiles, computeMapsSignature(mapFiles));
    }

    public void reloadMapsAndTheme(boolean dark, OnMapLongPressListener longPressListener) {
        reloadMapsAndTheme(dark ? AppPrefs.THEME_DARK : AppPrefs.THEME_LIGHT, longPressListener);
    }

    private void reloadMapsAndThemeInternal(
            String resolvedTheme,
            OnMapLongPressListener longPressListener,
            List<File> mapFiles,
            String signature) {
        this.themeMode = resolvedTheme;
        Parameters.ANTI_ALIASING = !AppPrefs.THEME_EINK.equals(this.themeMode);

        TileCache oldCache = this.tileCache;
        InMemoryTileCache oldRam = this.inMemoryTileCache;
        createTileCacheForCurrentGeneration();

        Layers layers = mapView.getLayerManager().getLayers();
        if (labelLayer != null) {
            layers.remove(labelLayer);
            labelLayer.onDestroy();
            labelLayer = null;
        }
        synchronized (dataStoreLock) {
            if (tileRendererLayer != null) {
                layers.remove(tileRendererLayer);
                // TileRendererLayer.onDestroy() already closes its MapDataStore; do not double-close.
                tileRendererLayer.onDestroy();
                tileRendererLayer = null;
            } else if (dataStore != null) {
                dataStore.close();
            }
            dataStore = null;
        }
        if (oldRam != null) {
            oldRam.purge();
        }
        if (oldCache != null) {
            try {
                oldCache.destroy();
            } catch (Throwable ignored) {
            }
        }
        rebuildMapLayer(longPressListener, mapFiles, signature);
        mapView.repaint();
    }

    private static String computeMapsSignature(List<File> mapFiles) {
        if (mapFiles == null || mapFiles.isEmpty()) {
            return "";
        }
        // Place names are chosen by language when the files are opened.
        StringBuilder sb = new StringBuilder(Locale.getDefault().toString()).append('|');
        for (int i = 0; i < mapFiles.size(); i++) {
            File f = mapFiles.get(i);
            if (i > 0) {
                sb.append('|');
            }
            sb.append(f.getAbsolutePath())
                    .append(':')
                    .append(f.length())
                    .append(':')
                    .append(f.lastModified());
        }
        return sb.toString();
    }

    private void rebuildMapLayer(
            final OnMapLongPressListener longPressListener,
            List<File> mapFiles,
            String signature) {
        List<MapFile> openedFiles = new ArrayList<MapFile>(mapFiles.size());
        for (int i = 0; i < mapFiles.size(); i++) {
            try {
                openedFiles.add(new PlainNameMapFile(mapFiles.get(i)));
            } catch (Throwable ignored) {
            }
        }
        MapDataStore store;
        if (openedFiles.size() == 1) {
            store = openedFiles.get(0);
        } else {
            MultiMapDataStore multi = new MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL);
            for (int i = 0; i < openedFiles.size(); i++) {
                multi.addMapDataStore(openedFiles.get(i), i == 0, i == 0);
            }
            store = multi;
        }
        synchronized (dataStoreLock) {
            this.dataStore = store;
        }
        this.loadedMapCount = openedFiles.size();
        this.loadedMapsSignature = signature != null ? signature : "";

        final int memClass = getMemoryClassMb(context);
        boolean useSeparateLabelLayer = memClass > 32;
        tileRendererLayer = new TileRendererLayer(
                tileCache,
                store,
                mapView.getModel().mapViewPosition,
                false,
                !useSeparateLabelLayer,
                useSeparateLabelLayer,
                AndroidGraphicFactory.INSTANCE
        ) {
            @Override
            public void draw(
                    BoundingBox boundingBox,
                    byte zoomLevel,
                    org.mapsforge.core.graphics.Canvas canvas,
                    Point topLeftPoint,
                    Rotation rotation) {
                super.draw(boundingBox, zoomLevel, canvas, topLeftPoint, rotation);
                if (this.displayModel == null || this.tileCache == null) {
                    return;
                }
                int tileSize = this.displayModel.getTileSize();
                if (tileSize <= 0) {
                    return;
                }
                List<TilePosition> tilePositions = LayerUtil.getTilePositions(
                        boundingBox, zoomLevel, topLeftPoint, tileSize);
                if (tilePositions == null || tilePositions.isEmpty()) {
                    return;
                }

                boolean allVisibleCached = true;
                for (int i = 0; i < tilePositions.size(); i++) {
                    TilePosition tp = tilePositions.get(i);
                    Tile tile = tp.tile;
                    if (!this.tileCache.containsKey(createJob(tile))) {
                        allVisibleCached = false;
                        if (!hasCachedParentTile(tile, 4)) {
                            drawCachedChildTilesFallback(canvas, tp, tile, zoomLevel, tileSize);
                        }
                    }
                }

                // Prefetching the parent zoom draws a tile four times the area: too much data
                // for a small heap while the user is still zooming.
                if (allVisibleCached && this.hasJobQueue && this.jobQueue != null
                        && memClass > LOW_MEMORY_CLASS_MB) {
                    prefetchIdleNeighborsAndParent(
                            boundingBox, zoomLevel, topLeftPoint, tileSize, memClass,
                            prefetchRoom(this.tileCache.getCapacityFirstLevel(), tilePositions.size()));
                }
            }

            private boolean hasCachedParentTile(Tile tile, int maxLevels) {
                Tile current = tile;
                for (int i = 0; i < maxLevels; i++) {
                    Tile parent = current.getParent();
                    if (parent == null) {
                        return false;
                    }
                    if (this.tileCache.containsKey(createJob(parent))) {
                        return true;
                    }
                    current = parent;
                }
                return false;
            }

            private void drawCachedChildTilesFallback(
                    org.mapsforge.core.graphics.Canvas canvas,
                    TilePosition tp,
                    Tile tile,
                    byte zoomLevel,
                    int tileSize) {
                if (zoomLevel >= 20 || tile.tileX < 0 || tile.tileY < 0) {
                    return;
                }
                int x = (int) Math.round(tp.point.x);
                int y = (int) Math.round(tp.point.y);
                int half = tileSize / 2;
                int quarter = tileSize / 4;
                byte childZoom = (byte) (zoomLevel + 1);
                boolean canCheckGrandChild = (zoomLevel + 2) <= 20;
                byte grandChildZoom = (byte) (zoomLevel + 2);

                for (int dx = 0; dx < 2; dx++) {
                    for (int dy = 0; dy < 2; dy++) {
                        Tile childTile = new Tile(
                                tile.tileX * 2 + dx,
                                tile.tileY * 2 + dy,
                                childZoom,
                                tileSize);
                        TileBitmap bmp = this.tileCache.getImmediately(createJob(childTile));
                        if (bmp != null) {
                            drawSubTileBitmap(
                                    canvas,
                                    bmp,
                                    tileSize,
                                    x + dx * half,
                                    y + dy * half,
                                    x + (dx + 1) * half,
                                    y + (dy + 1) * half);
                        } else if (canCheckGrandChild) {
                            for (int sdx = 0; sdx < 2; sdx++) {
                                for (int sdy = 0; sdy < 2; sdy++) {
                                    int gx = dx * 2 + sdx;
                                    int gy = dy * 2 + sdy;
                                    Tile grandChild = new Tile(
                                            childTile.tileX * 2 + sdx,
                                            childTile.tileY * 2 + sdy,
                                            grandChildZoom,
                                            tileSize);
                                    TileBitmap grandBmp = this.tileCache.getImmediately(createJob(grandChild));
                                    if (grandBmp != null) {
                                        drawSubTileBitmap(
                                                canvas,
                                                grandBmp,
                                                tileSize,
                                                x + gx * quarter,
                                                y + gy * quarter,
                                                x + (gx + 1) * quarter,
                                                y + (gy + 1) * quarter);
                                    }
                                }
                            }
                        }
                    }
                }
            }

            private void drawSubTileBitmap(
                    org.mapsforge.core.graphics.Canvas canvas,
                    TileBitmap bmp,
                    int tileSize,
                    int dstLeft,
                    int dstTop,
                    int dstRight,
                    int dstBottom) {
                boolean prevFilter = canvas.isFilterBitmap();
                canvas.setFilterBitmap(false);
                try {
                    canvas.drawBitmap(
                            bmp,
                            0, 0, tileSize, tileSize,
                            dstLeft, dstTop, dstRight, dstBottom);
                } finally {
                    canvas.setFilterBitmap(prevFilter);
                    bmp.decrementRefCount();
                }
            }

            private void prefetchIdleNeighborsAndParent(
                    BoundingBox boundingBox,
                    byte zoomLevel,
                    Point topLeftPoint,
                    int tileSize,
                    int deviceMemClass,
                    int room) {
                MapDataStore storeRef = getMapDataStore();
                if (storeRef == null) {
                    return;
                }
                final int maxPrefetchJobs = 12;
                int queued = 0;
                // Counts cached tiles too: together with the visible ones, everything asked for
                // here must fit in the cache.
                int wanted = 0;

                if (zoomLevel > 4) {
                    Set<Tile> parentTiles = LayerUtil.getTiles(
                            boundingBox, (byte) (zoomLevel - 1), tileSize);
                    if (parentTiles != null) {
                        for (Tile parentTile : parentTiles) {
                            if (queued >= maxPrefetchJobs) {
                                return;
                            }
                            if (parentTile != null && storeRef.supportsTile(parentTile)) {
                                if (++wanted > room) {
                                    return;
                                }
                                RendererJob pJob = createJob(parentTile);
                                if (!this.tileCache.containsKey(pJob)) {
                                    this.jobQueue.add(pJob);
                                    queued++;
                                }
                            }
                        }
                    }
                }

                if (deviceMemClass > 64) {
                    List<TilePosition> marginPositions = LayerUtil.getTilePositions(
                            boundingBox, zoomLevel, topLeftPoint, tileSize, 1);
                    Set<Tile> boundsTiles = LayerUtil.getTiles(boundingBox, zoomLevel, tileSize);
                    if (marginPositions != null) {
                        for (int i = 0; i < marginPositions.size(); i++) {
                            if (queued >= maxPrefetchJobs) {
                                return;
                            }
                            Tile marginTile = marginPositions.get(i).tile;
                            if (marginTile != null && storeRef.supportsTile(marginTile)
                                    && !boundsTiles.contains(marginTile)) {
                                if (++wanted > room) {
                                    return;
                                }
                                RendererJob job = createJob(marginTile);
                                if (!this.tileCache.containsKey(job)) {
                                    this.jobQueue.add(job);
                                    queued++;
                                }
                            }
                        }
                    }
                }
            }

            @Override
            public boolean onTap(LatLong tapLatLong, Point layerXY, Point tapXY) {
                OnMapTapListener listener = onMapTapListener;
                if (listener != null && tapLatLong != null) {
                    handleMapTapAsync(tapLatLong.latitude, tapLatLong.longitude, listener);
                    return true;
                }
                return super.onTap(tapLatLong, layerXY, tapXY);
            }

            @Override
            public boolean onLongPress(LatLong tapLatLong, Point layerXY, Point tapXY) {
                if (longPressListener != null && tapLatLong != null) {
                    longPressListener.onMapLongPress(tapLatLong.latitude, tapLatLong.longitude);
                    return true;
                }
                return super.onLongPress(tapLatLong, layerXY, tapXY);
            }
        };
        tileRendererLayer.setXmlRenderTheme(ThemeAssets.loadTheme(context, themeMode));

        Layers layers = mapView.getLayerManager().getLayers();
        layers.add(0, tileRendererLayer);
        if (useSeparateLabelLayer && tileRendererLayer.getLabelStore() != null) {
            // Not ThreadedLabelLayer: up to 0.25.0 it asks for the names of an area only once, so
            // names of tiles that finish drawing later never show until the map moves on.
            labelLayer = new LabelLayer(AndroidGraphicFactory.INSTANCE, tileRendererLayer.getLabelStore());
            layers.add(1, labelLayer);
        }
        ensureOverlayOrder(layers);
    }

    private void handleMapTapAsync(
            final double lat,
            final double lon,
            final OnMapTapListener listener) {
        final int seq = tapQuerySeq.incrementAndGet();
        final int tileSize = mapView.getModel().displayModel.getTileSize();
        final int zoom = getZoomLevel();
        final float density = context.getResources().getDisplayMetrics().density;
        final boolean preferJa = "ja".equals(Locale.getDefault().getLanguage());

        long mapSize = MercatorProjection.getMapSize((byte) Math.max(3, Math.min(20, zoom)), tileSize);
        double metersPerPx = MercatorProjection.calculateGroundResolution(lat, mapSize);
        final double hitRadiusMeters = MapTapPolicy.hitRadiusMeters(density, metersPerPx);

        mapQueryExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (destroyed || seq != tapQuerySeq.get()) {
                    return;
                }
                final MapDataStore storeSnapshot;
                synchronized (dataStoreLock) {
                    storeSnapshot = !destroyed ? dataStore : null;
                }
                MapFileSearcher.TapMatch match = (storeSnapshot != null)
                        ? MapFileSearcher.selectAtTap(
                                storeSnapshot, tileSize, lat, lon, hitRadiusMeters, zoom, preferJa)
                        : null;
                if (destroyed || seq != tapQuerySeq.get()) {
                    return;
                }
                final MapFileSearcher.TapMatch finalMatch = match;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!destroyed && seq == tapQuerySeq.get()) {
                            listener.onMapTapped(lat, lon, finalMatch);
                        }
                    }
                });
            }
        });
    }

    public void resolveNearestLabelAsync(
            final double lat,
            final double lon,
            final OnNearestLabelListener callback) {
        if (callback == null) {
            return;
        }
        final int tileSize = mapView.getModel().displayModel.getTileSize();
        final boolean preferJa = "ja".equals(Locale.getDefault().getLanguage());
        mapQueryExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (destroyed) {
                    return;
                }
                final MapDataStore storeSnapshot;
                synchronized (dataStoreLock) {
                    storeSnapshot = !destroyed ? dataStore : null;
                }
                MapFileSearcher.TapMatch match = (storeSnapshot != null)
                        ? MapFileSearcher.inspectNearTap(
                                storeSnapshot, tileSize, lat, lon, 65.0, preferJa)
                        : null;
                if (destroyed) {
                    return;
                }
                final MapFileSearcher.TapMatch finalMatch = match;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!destroyed) {
                            callback.onNearestLabelResolved(lat, lon, finalMatch);
                        }
                    }
                });
            }
        });
    }

    public void setCenterAndZoom(double lat, double lon, int zoom) {
        mapView.setCenter(new LatLong(lat, lon));
        if (zoom > 0) {
            mapView.setZoomLevel((byte) zoom);
        }
    }

    public void setCenter(double lat, double lon) {
        mapView.setCenter(new LatLong(lat, lon));
    }

    /** Centers navigation by shifting the camera in Mercator pixels, not the framebuffer. */
    public void setCenterForNavigation(double lat, double lon, int targetZoom, float upBearingDeg,
            double shiftPx, boolean applyRotation) {
        int effectiveZoom = targetZoom > 0 ? targetZoom : getZoomLevel();
        byte min = mapView.getModel().mapViewPosition.getZoomLevelMin();
        byte max = mapView.getModel().mapViewPosition.getZoomLevelMax();
        effectiveZoom = Math.max(min, Math.min(max, effectiveZoom));
        int tileSize = mapView.getModel().displayModel.getTileSize();
        long mapSize = MercatorProjection.getMapSize((byte) effectiveZoom, tileSize);
        double pixelX = MercatorProjection.longitudeToPixelX(Math.max(-180.0, Math.min(180.0, lon)), mapSize);
        double pixelY = MercatorProjection.latitudeToPixelY(Math.max(-85.0, Math.min(85.0, lat)), mapSize);
        double bearing = Float.isNaN(upBearingDeg) || Float.isInfinite(upBearingDeg) ? 0.0 : upBearingDeg;
        double[] delta = GeoMath.computeLookAheadPixelDelta(bearing, shiftPx);
        pixelX = Math.max(0.0, Math.min((double) mapSize, pixelX + delta[0]));
        pixelY = Math.max(0.0, Math.min((double) mapSize, pixelY + delta[1]));
        double shiftedLat = Math.max(-85.0, Math.min(85.0, MercatorProjection.pixelYToLatitude(pixelY, mapSize)));
        double shiftedLon = Math.max(-180.0, Math.min(180.0, MercatorProjection.pixelXToLongitude(pixelX, mapSize)));
        setCenterAndZoom(shiftedLat, shiftedLon, targetZoom);
        if (applyRotation && !Float.isNaN(upBearingDeg) && !Float.isInfinite(upBearingDeg)) {
            setBearingDegrees(upBearingDeg);
        }
    }

    /**
     * Fits the given polyline points within the unobscured map area (excluding top chrome and
     * bottom sheet insets) at North-Up orientation so an entire calculated or imported route
     * is immediately visible.
     */
    public void fitPointsInViewport(List<double[]> points, int topInsetPx, int bottomInsetPx) {
        double[] bounds = GeoMath.computeBoundingBox(points);
        if (bounds == null) {
            return;
        }
        double minLat = Math.max(-85.0, Math.min(85.0, bounds[0]));
        double minLon = Math.max(-180.0, Math.min(180.0, bounds[1]));
        double maxLat = Math.max(-85.0, Math.min(85.0, bounds[2]));
        double maxLon = Math.max(-180.0, Math.min(180.0, bounds[3]));
        double centerLat = (minLat + maxLat) * 0.5;
        double centerLon = (minLon + maxLon) * 0.5;

        resetNorth();

        int viewW = mapView.getWidth();
        int viewH = mapView.getHeight();
        if (viewW <= 0 || viewH <= 0) {
            setCenterAndZoom(centerLat, centerLon, 14);
            return;
        }

        int safeTop = Math.max(0, Math.min(viewH / 2, topInsetPx));
        int safeBottom = Math.max(0, Math.min(viewH - safeTop - 1, bottomInsetPx));
        int visibleH = Math.max(120, viewH - safeTop - safeBottom);

        int targetZoom;
        int tileSize = mapView.getModel().displayModel.getTileSize();
        if ((maxLat - minLat) < 1e-6 && (maxLon - minLon) < 1e-6) {
            targetZoom = 16;
        } else {
            int availW = Math.max(120, Math.round(viewW * 0.80f));
            int availH = Math.max(120, Math.round(visibleH * 0.78f));
            BoundingBox bb = new BoundingBox(minLat, minLon, maxLat, maxLon);
            byte fitZoom = LatLongUtils.zoomForBounds(new Dimension(availW, availH), bb, tileSize);
            targetZoom = Math.max(4, Math.min(18, fitZoom));
        }

        double offsetY = (safeBottom - safeTop) * 0.5;
        long mapSize = MercatorProjection.getMapSize((byte) targetZoom, tileSize);
        double shiftedPixelY = MercatorProjection.latitudeToPixelY(centerLat, mapSize) + offsetY;
        shiftedPixelY = Math.max(0.0, Math.min((double) mapSize, shiftedPixelY));
        double shiftedLat = Math.max(-85.0, Math.min(85.0,
                MercatorProjection.pixelYToLatitude(shiftedPixelY, mapSize)));

        setCenterAndZoom(shiftedLat, centerLon, targetZoom);
        mapView.repaint();
    }

    public void zoomIn() {
        byte z = mapView.getModel().mapViewPosition.getZoomLevel();
        if (z < 20) {
            mapView.setZoomLevel((byte) (z + 1));
        }
    }

    public void zoomOut() {
        byte z = mapView.getModel().mapViewPosition.getZoomLevel();
        if (z > 3) {
            mapView.setZoomLevel((byte) (z - 1));
        }
    }

    public void resetNorth() {
        mapView.getMapViewProjection();
        mapView.getModel().mapViewPosition.setPivot(null);
        mapView.rotate(new Rotation(0f, 0f, 0f));
        mapView.repaint();
    }

    public void setBearingDegrees(float bearingDeg) {
        int viewW = mapView.getWidth();
        int viewH = mapView.getHeight();
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        float w = viewW * 0.5f;
        float h = viewH * 0.5f;
        mapView.rotate(new Rotation(-bearingDeg, w, h));
        mapView.repaint();
    }

    public LatLong getCenter() {
        return mapView.getModel().mapViewPosition.getCenter();
    }

    public int getZoomLevel() {
        return mapView.getModel().mapViewPosition.getZoomLevel();
    }

    public boolean isPointInViewport(double lat, double lon) {
        if (!BookmarkItem.isValidCoordinate(lat, lon)) {
            return false;
        }
        int viewW = mapView.getWidth();
        int viewH = mapView.getHeight();
        if (viewW <= 0 || viewH <= 0) {
            return false;
        }
        try {
            Point p = mapView.getMapViewProjection().toPixels(new LatLong(lat, lon));
            return p != null && p.x >= 0.0 && p.x <= viewW && p.y >= 0.0 && p.y <= viewH;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public void showPin(double lat, double lon) {
        Layers layers = mapView.getLayerManager().getLayers();
        LatLong pos = new LatLong(lat, lon);
        if (pinMarker != null && layers.contains(pinMarker)) {
            pinMarker.setLatLong(pos);
            mapView.repaint();
            return;
        }
        if (pinMarker != null) {
            layers.remove(pinMarker);
            pinMarker.onDestroy();
            pinMarker = null;
        }
        org.mapsforge.core.graphics.Bitmap bmp = getOrCreatePinBitmap();
        bmp.incrementRefCount();
        pinMarker = new Marker(pos, bmp, 0, -bmp.getHeight() / 2) {
            @Override
            public boolean onTap(LatLong tapLatLong, Point layerXY, Point tapXY) {
                // A tap on the pin itself is not a tap on empty map: the selection stays.
                return contains(layerXY, tapXY, mapView);
            }
        };
        pinMarker.setBillboard(true);
        layers.add(pinMarker);
        ensureOverlayOrder(layers);
        mapView.repaint();
    }

    public void clearPin() {
        if (pinMarker != null) {
            mapView.getLayerManager().getLayers().remove(pinMarker);
            pinMarker.onDestroy();
            pinMarker = null;
            mapView.repaint();
        }
    }

    public void showSpotlightScope(double centerLat, double centerLon, double radiusMeters, boolean loading) {
        if (!BookmarkItem.isValidCoordinate(centerLat, centerLon) || radiusMeters <= 0.0 || Double.isNaN(radiusMeters)) {
            return;
        }
        Layers layers = mapView.getLayerManager().getLayers();
        if (spotlightScopeLayer == null) {
            spotlightScopeLayer = new SpotlightScopeLayer();
        }
        spotlightScopeLayer.update(new LatLong(centerLat, centerLon), radiusMeters, loading);
        if (!layers.contains(spotlightScopeLayer)) {
            layers.add(spotlightScopeLayer);
        }
        ensureOverlayOrder(layers);
        mapView.repaint();
    }

    public void clearSpotlightScope() {
        if (spotlightScopeLayer != null) {
            mapView.getLayerManager().getLayers().remove(spotlightScopeLayer);
            spotlightScopeLayer = null;
            mapView.repaint();
        }
    }

    public void showSpotlightPins(List<SearchScorer.Candidate> candidates, String categoryKey) {
        clearSpotlightMarkersOnly();
        if (candidates == null || candidates.isEmpty()) {
            return;
        }
        String key = (categoryKey != null && !categoryKey.trim().isEmpty()) ? categoryKey.trim() : "default";
        this.spotlightCategoryKey = key;
        Layers layers = mapView.getLayerManager().getLayers();
        org.mapsforge.core.graphics.Bitmap sharedBmp = getOrCreateSpotlightBitmap(key);

        int count = Math.min(15, candidates.size());
        for (int i = 0; i < count; i++) {
            final SearchScorer.Candidate candidate = candidates.get(i);
            if (candidate == null) {
                continue;
            }
            spotlightCandidates.add(candidate);
            sharedBmp.incrementRefCount();
            Marker marker = new Marker(
                    new LatLong(candidate.getLat(), candidate.getLon()),
                    sharedBmp,
                    0,
                    -sharedBmp.getHeight() / 2) {
                @Override
                public boolean onTap(LatLong tapLatLong, Point layerXY, Point tapXY) {
                    if (contains(layerXY, tapXY, mapView)) {
                        OnMapTapListener listener = onMapTapListener;
                        if (listener != null) {
                            listener.onSpotlightPinTapped(candidate);
                            return true;
                        }
                    }
                    return false;
                }
            };
            marker.setBillboard(true);
            spotlightMarkers.add(marker);
            layers.add(marker);
        }
        ensureOverlayOrder(layers);
        mapView.repaint();
    }

    private void clearSpotlightMarkersOnly() {
        boolean hadMarkers = !spotlightMarkers.isEmpty();
        spotlightCategoryKey = null;
        spotlightCandidates.clear();
        if (hadMarkers) {
            Layers layers = mapView.getLayerManager().getLayers();
            for (int i = 0; i < spotlightMarkers.size(); i++) {
                Marker marker = spotlightMarkers.get(i);
                layers.remove(marker);
                marker.onDestroy();
            }
            spotlightMarkers.clear();
            mapView.repaint();
        }
    }

    public void clearSpotlightPins() {
        clearSpotlightMarkersOnly();
        clearSpotlightScope();
    }

    public String getSpotlightCategoryKey() {
        return spotlightCategoryKey;
    }

    public List<SearchScorer.Candidate> getSpotlightCandidates() {
        return Collections.unmodifiableList(new ArrayList<SearchScorer.Candidate>(spotlightCandidates));
    }

    public void showMyLocation(double lat, double lon, float accuracyMeters) {
        showMyLocation(lat, lon, accuracyMeters, Float.NaN, false);
    }

    public void showMyLocation(double lat, double lon, float accuracyMeters, float headingDegrees) {
        showMyLocation(lat, lon, accuracyMeters, headingDegrees, true);
    }

    private void showMyLocation(double lat, double lon, float accuracyMeters, float headingDegrees, boolean updateHeading) {
        Layers layers = mapView.getLayerManager().getLayers();
        LatLong pos = new LatLong(lat, lon);
        if (myLocationLayer == null) {
            myLocationLayer = new LocationMarkerLayer();
            myLocationLayer.setStale(pendingMyLocationStale);
            myLocationLayer.setManual(pendingMyLocationManual, pendingMyLocationBadge);
            myLocationLayer.update(pos, accuracyMeters, updateHeading ? headingDegrees : Float.NaN);
            layers.add(myLocationLayer);
        } else {
            if (updateHeading) {
                myLocationLayer.update(pos, accuracyMeters, headingDegrees);
            } else {
                myLocationLayer.updatePosition(pos, accuracyMeters);
            }
            ensureOverlayOrder(layers);
        }
        mapView.repaint();
    }

    /**
     * Draws the location marker greyed out when the fix is too old to stand for "here and now".
     * Changing back to {@code false} restores the normal blue marker.
     */
    public void setMyLocationStale(boolean stale) {
        if (myLocationLayer == null) {
            pendingMyLocationStale = stale;
            return;
        }
        if (myLocationLayer.setStale(stale)) {
            mapView.repaint();
        }
    }

    /**
     * Draws the location marker as hand-set (hollow, with {@code badge} beside it) or as a device
     * fix. Kept until changed, like the stale look.
     */
    public void setMyLocationManual(boolean manual, String badge) {
        pendingMyLocationManual = manual;
        pendingMyLocationBadge = badge;
        if (myLocationLayer != null && myLocationLayer.setManual(manual, badge)) {
            mapView.repaint();
        }
    }

    /** Removes the location marker until the next {@link #showMyLocation}. */
    public void hideMyLocation() {
        if (myLocationLayer != null) {
            mapView.getLayerManager().getLayers().remove(myLocationLayer);
            myLocationLayer = null;
            mapView.repaint();
        }
    }

    /** Ground resolution at the map center, in meters per screen pixel; NaN if unknown. */
    public double metersPerPixelAtCenter() {
        LatLong center = getCenter();
        if (center == null) {
            return Double.NaN;
        }
        int tileSize = mapView.getModel().displayModel.getTileSize();
        long mapSize = MercatorProjection.getMapSize((byte) getZoomLevel(), tileSize);
        return MercatorProjection.calculateGroundResolution(center.latitude, mapSize);
    }

    public void updateMyLocationHeading(float headingDegrees) {
        if (myLocationLayer == null) {
            return;
        }
        if (myLocationLayer.setHeadingDegrees(headingDegrees)) {
            mapView.repaint();
        }
    }

    public void showRoute(List<double[]> points, boolean isDirectLine) {
        List<List<double[]>> segs = (points != null && !points.isEmpty())
                ? Collections.singletonList(points)
                : Collections.<List<double[]>>emptyList();
        showRouteSegments(segs, isDirectLine);
    }

    public void showRouteSegments(List<List<double[]>> segments, boolean isDirectLine) {
        Layers layers = mapView.getLayerManager().getLayers();
        for (int i = 0; i < routePolylines.size(); i++) {
            layers.remove(routePolylines.get(i));
        }
        routePolylines.clear();

        if (segments == null || segments.isEmpty()) {
            mapView.repaint();
            return;
        }
        for (int s = 0; s < segments.size(); s++) {
            List<double[]> seg = segments.get(s);
            if (seg == null || seg.size() < 2) {
                continue;
            }
            org.mapsforge.core.graphics.Paint paint = AndroidGraphicFactory.INSTANCE.createPaint();
            paint.setColor(isDirectLine ? 0xFF5F6368 : 0xFF1A73E8);
            paint.setStrokeWidth(isDirectLine ? 6f : 10f);
            paint.setStyle(Style.STROKE);
            if (isDirectLine) {
                paint.setDashPathEffect(new float[] { 14f, 10f });
            }
            Polyline poly = new Polyline(paint, AndroidGraphicFactory.INSTANCE);
            List<LatLong> coords = poly.getLatLongs();
            for (int i = 0; i < seg.size(); i++) {
                double[] p = seg.get(i);
                coords.add(new LatLong(p[0], p[1]));
            }
            routePolylines.add(poly);
            layers.add(poly);
        }
        ensureOverlayOrder(layers);
        mapView.repaint();
    }

    public void clearRoute() {
        if (!routePolylines.isEmpty()) {
            Layers layers = mapView.getLayerManager().getLayers();
            for (int i = 0; i < routePolylines.size(); i++) {
                layers.remove(routePolylines.get(i));
            }
            routePolylines.clear();
            mapView.repaint();
        }
    }

    public void showRecordedTrack(List<double[]> points) {
        Layers layers = mapView.getLayerManager().getLayers();
        if (points == null || points.isEmpty()) {
            clearRecordedTrack();
            return;
        }
        List<LatLong> coords = new ArrayList<LatLong>(points.size());
        for (int i = 0; i < points.size(); i++) {
            double[] p = points.get(i);
            coords.add(new LatLong(p[0], p[1]));
        }
        trackPointCount = coords.size();
        if (trackPolyline == null) {
            trackPolyline = createTrackPolyline();
        }
        trackPolyline.setPoints(coords);
        if (coords.size() >= 2 && !layers.contains(trackPolyline)) {
            layers.add(trackPolyline);
            ensureOverlayOrder(layers);
        } else if (coords.size() < 2 && layers.contains(trackPolyline)) {
            layers.remove(trackPolyline);
        }
        if (coords.size() >= 2) {
            mapView.repaint();
        }
    }

    public void appendRecordedTrackPoint(double lat, double lon) {
        Layers layers = mapView.getLayerManager().getLayers();
        if (trackPolyline == null) {
            trackPolyline = createTrackPolyline();
            trackPointCount = 0;
        }
        trackPolyline.addPoint(new LatLong(lat, lon));
        trackPointCount++;
        if (trackPointCount >= 2) {
            if (!layers.contains(trackPolyline)) {
                layers.add(trackPolyline);
                ensureOverlayOrder(layers);
            }
            mapView.repaint();
        }
    }

    public void clearRecordedTrack() {
        trackPointCount = 0;
        if (trackPolyline != null) {
            mapView.getLayerManager().getLayers().remove(trackPolyline);
            trackPolyline = null;
            mapView.repaint();
        }
    }

    private Polyline createTrackPolyline() {
        org.mapsforge.core.graphics.Paint paint = AndroidGraphicFactory.INSTANCE.createPaint();
        paint.setColor(0xFF0F9D58);
        paint.setStrokeWidth(6f);
        paint.setStyle(Style.STROKE);
        return new Polyline(paint, AndroidGraphicFactory.INSTANCE);
    }

    private void ensureOverlayOrder(Layers layers) {
        moveLayerToEnd(layers, labelLayer);
        moveLayerToEnd(layers, spotlightScopeLayer);
        for (int i = 0; i < spotlightMarkers.size(); i++) {
            moveLayerToEnd(layers, spotlightMarkers.get(i));
        }
        moveLayerToEnd(layers, pinMarker);
        moveLayerToEnd(layers, myLocationLayer);
    }

    private static void moveLayerToEnd(Layers layers, Layer layer) {
        if (layer == null || !layers.contains(layer)) {
            return;
        }
        int lastIndex = layers.size() - 1;
        if (lastIndex >= 0 && layers.get(lastIndex) != layer) {
            layers.remove(layer);
            layers.add(layer);
        }
    }

    public void trimMemory() {
        if (inMemoryTileCache != null) {
            inMemoryTileCache.purge();
        }
        AndroidGraphicFactory.clearResourceMemoryCache();
    }

    public void destroy() {
        destroyed = true;
        mapQueryExecutor.shutdownNow();
        if (inputListener != null) {
            mapView.removeInputListener(inputListener);
            inputListener = null;
        }
        clearLayers();
        if (pinBitmap != null) {
            if (!pinBitmap.isDestroyed()) {
                pinBitmap.decrementRefCount();
            }
            pinBitmap = null;
        }
        for (org.mapsforge.core.graphics.Bitmap bmp : spotlightBitmapCache.values()) {
            if (bmp != null && !bmp.isDestroyed()) {
                bmp.decrementRefCount();
            }
        }
        spotlightBitmapCache.clear();
        if (inMemoryTileCache != null) {
            inMemoryTileCache.purge();
            inMemoryTileCache = null;
        }
        if (tileCache != null) {
            tileCache.destroy();
            tileCache = null;
        }
        mapView.destroyAll();
    }

    private void clearLayers() {
        Layers layers = mapView.getLayerManager().getLayers();
        layers.clear();
        spotlightCandidates.clear();
        spotlightCategoryKey = null;
        spotlightScopeLayer = null;
        for (int i = 0; i < spotlightMarkers.size(); i++) {
            spotlightMarkers.get(i).onDestroy();
        }
        spotlightMarkers.clear();
        if (pinMarker != null) {
            pinMarker.onDestroy();
            pinMarker = null;
        }
        if (labelLayer != null) {
            labelLayer.onDestroy();
            labelLayer = null;
        }
        synchronized (dataStoreLock) {
            if (tileRendererLayer != null) {
                // TileRendererLayer.onDestroy() already closes its MapDataStore; do not double-close.
                tileRendererLayer.onDestroy();
                tileRendererLayer = null;
            } else if (dataStore != null) {
                dataStore.close();
            }
            dataStore = null;
        }
        routePolylines.clear();
        trackPolyline = null;
        trackPointCount = 0;
        myLocationLayer = null;
    }

    private org.mapsforge.core.graphics.Bitmap getOrCreatePinBitmap() {
        if (pinBitmap == null || pinBitmap.isDestroyed()) {
            float density = Math.max(0.75f, context.getResources().getDisplayMetrics().density);
            pinBitmap = createPinBitmap(0xFFD93025, density);
        }
        return pinBitmap;
    }

    private org.mapsforge.core.graphics.Bitmap getOrCreateSpotlightBitmap(String categoryKey) {
        org.mapsforge.core.graphics.Bitmap cached = spotlightBitmapCache.get(categoryKey);
        if (cached != null && !cached.isDestroyed()) {
            return cached;
        }
        float density = Math.max(0.75f, context.getResources().getDisplayMetrics().density);
        org.mapsforge.core.graphics.Bitmap created = createSpotlightBitmap(categoryKey, density);
        spotlightBitmapCache.put(categoryKey, created);
        return created;
    }

    private static void cleanupStaleTileCacheDirsAsync(final File cacheRoot) {
        if (cacheRoot == null) {
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                cleanupStaleTileCacheDirs(cacheRoot);
            }
        }, "pp-cache-gc");
        t.setDaemon(true);
        t.start();
    }

    private static void cleanupStaleTileCacheDirs(File cacheRoot) {
        if (cacheRoot == null || !cacheRoot.isDirectory()) {
            return;
        }
        File[] children = cacheRoot.listFiles();
        if (children == null) {
            return;
        }
        for (int i = 0; i < children.length; i++) {
            File child = children[i];
            String name = child.getName();
            if (name.startsWith(TILE_CACHE_PREFIX)) {
                deleteRecursive(child);
            }
        }
    }

    private static void deleteRecursive(File target) {
        if (target == null || !target.exists()) {
            return;
        }
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    deleteRecursive(children[i]);
                }
            }
        }
        target.delete();
    }

    /**
     * Lightweight overlay rendering the search scope circle and origin center mark.
     */
    private static final class SpotlightScopeLayer extends Layer {
        private final org.mapsforge.core.graphics.Paint fillPaint;
        private final org.mapsforge.core.graphics.Paint strokePaint;
        private final org.mapsforge.core.graphics.Paint centerPaint;

        private LatLong center;
        private double radiusMeters;
        private boolean loading;

        SpotlightScopeLayer() {
            AndroidGraphicFactory gf = AndroidGraphicFactory.INSTANCE;
            fillPaint = gf.createPaint();
            fillPaint.setColor(0x121A73E8);
            fillPaint.setStyle(Style.FILL);

            strokePaint = gf.createPaint();
            strokePaint.setColor(0x881A73E8);
            strokePaint.setStyle(Style.STROKE);
            strokePaint.setStrokeWidth(2f);
            strokePaint.setDashPathEffect(new float[] { 12f, 8f });

            centerPaint = gf.createPaint();
            centerPaint.setColor(0x991A73E8);
            centerPaint.setStyle(Style.STROKE);
            centerPaint.setStrokeWidth(2f);
        }

        synchronized void update(LatLong center, double radiusMeters, boolean loading) {
            this.center = center;
            this.radiusMeters = radiusMeters;
            this.loading = loading;
        }

        @Override
        public void draw(
                BoundingBox boundingBox,
                byte zoomLevel,
                org.mapsforge.core.graphics.Canvas canvas,
                Point topLeftPoint,
                Rotation rotation) {
            LatLong pos;
            double radius;
            boolean isLoading;
            synchronized (this) {
                pos = this.center;
                radius = this.radiusMeters;
                isLoading = this.loading;
            }
            if (pos == null || radius <= 0.0 || displayModel == null) {
                return;
            }

            int tileSize = displayModel.getTileSize();
            long mapSize = MercatorProjection.getMapSize(zoomLevel, tileSize);
            double cx = MercatorProjection.longitudeToPixelX(pos.longitude, mapSize) - topLeftPoint.x;
            double cy = MercatorProjection.latitudeToPixelY(pos.latitude, mapSize) - topLeftPoint.y;
            double radiusPx = MercatorProjection.metersToPixels((float) radius, pos.latitude, mapSize);
            if (Double.isNaN(radiusPx) || Double.isInfinite(radiusPx)) {
                return;
            }

            float scale = displayModel.getScaleFactor();
            if (scale <= 0f) {
                scale = 1f;
            }
            if (radiusPx < 8.0) {
                radiusPx = 8.0;
            }

            int viewW = canvas.getWidth();
            int viewH = canvas.getHeight();
            double maxFillRadius = Math.max(viewW, viewH) * 4.0;
            boolean strokeOnly = maxFillRadius > 0.0 && radiusPx > maxFillRadius;

            Rectangle canvasBounds = new Rectangle(0, 0, viewW, viewH);
            if (!canvasBounds.intersectsCircle(cx, cy, radiusPx + 4.0)) {
                return;
            }

            int cxInt = (int) Math.round(cx);
            int cyInt = (int) Math.round(cy);
            int radInt = (int) Math.round(radiusPx);

            strokePaint.setStrokeWidth(Math.max(1.5f, (isLoading ? 2.4f : 2.0f) * scale));
            if (!strokeOnly) {
                canvas.drawCircle(cxInt, cyInt, radInt, fillPaint);
                canvas.drawCircle(cxInt, cyInt, radInt, strokePaint);
            } else if (radiusPx <= 100000.0) {
                canvas.drawCircle(cxInt, cyInt, radInt, strokePaint);
            }

            if (canvasBounds.intersectsCircle(cx, cy, 6.0 * scale)) {
                centerPaint.setStrokeWidth(Math.max(1.5f, 1.8f * scale));
                int centerRad = Math.max(3, Math.round(4f * scale));
                canvas.drawCircle(cxInt, cyInt, centerRad, centerPaint);
            }
        }
    }

    /**
     * Custom current-location overlay drawing a zoom-adaptive dot, directional heading cone/arrow,
     * and clamped GPS accuracy halo in map-north canvas coordinates.
     */
    private static final int FRESH_MARKER_COLOR = 0xFF1A73E8;
    private static final int STALE_MARKER_COLOR = 0xFF8A9099;

    private static final class LocationMarkerLayer extends Layer {
        private final org.mapsforge.core.graphics.Paint accFillPaint;
        private final org.mapsforge.core.graphics.Paint accStrokePaint;
        private final org.mapsforge.core.graphics.Paint conePaint;
        private final org.mapsforge.core.graphics.Paint arrowFillPaint;
        private final org.mapsforge.core.graphics.Paint arrowStrokePaint;
        private final org.mapsforge.core.graphics.Paint dotFillPaint;
        private final org.mapsforge.core.graphics.Paint dotStrokePaint;
        private final org.mapsforge.core.graphics.Paint badgeFillPaint;
        private final org.mapsforge.core.graphics.Paint badgeStrokePaint;
        private final Path reusablePath;

        private LatLong latLong;
        private float accuracyMeters;
        private float headingDegrees = Float.NaN;
        private boolean stale;
        /** Set by hand: drawn as a hollow dot with a small badge. */
        private boolean manual;
        private String badge = "";

        LocationMarkerLayer() {
            AndroidGraphicFactory gf = AndroidGraphicFactory.INSTANCE;
            accFillPaint = gf.createPaint();
            accFillPaint.setColor(0x221A73E8);
            accFillPaint.setStyle(Style.FILL);

            accStrokePaint = gf.createPaint();
            accStrokePaint.setColor(0x551A73E8);
            accStrokePaint.setStyle(Style.STROKE);
            accStrokePaint.setStrokeWidth(2f);

            conePaint = gf.createPaint();
            conePaint.setColor(0x441A73E8);
            conePaint.setStyle(Style.FILL);

            arrowFillPaint = gf.createPaint();
            arrowFillPaint.setColor(0xFF1A73E8);
            arrowFillPaint.setStyle(Style.FILL);

            arrowStrokePaint = gf.createPaint();
            arrowStrokePaint.setColor(Color.WHITE);
            arrowStrokePaint.setStyle(Style.STROKE);
            arrowStrokePaint.setStrokeJoin(Join.ROUND);
            arrowStrokePaint.setStrokeCap(Cap.ROUND);

            dotFillPaint = gf.createPaint();
            dotFillPaint.setColor(0xFF1A73E8);
            dotFillPaint.setStyle(Style.FILL);

            dotStrokePaint = gf.createPaint();
            dotStrokePaint.setColor(Color.WHITE);
            dotStrokePaint.setStyle(Style.STROKE);

            badgeFillPaint = gf.createPaint();
            badgeFillPaint.setColor(0xFF1A73E8);
            badgeFillPaint.setStyle(Style.FILL);
            badgeFillPaint.setTextAlign(Align.CENTER);
            badgeFillPaint.setTypeface(FontFamily.DEFAULT, FontStyle.BOLD);

            badgeStrokePaint = gf.createPaint();
            badgeStrokePaint.setColor(Color.WHITE);
            badgeStrokePaint.setStyle(Style.STROKE);
            badgeStrokePaint.setTextAlign(Align.CENTER);
            badgeStrokePaint.setTypeface(FontFamily.DEFAULT, FontStyle.BOLD);

            reusablePath = gf.createPath();
        }

        synchronized void update(LatLong pos, float accuracyMeters, float headingDeg) {
            this.latLong = pos;
            this.accuracyMeters = accuracyMeters;
            if (!Float.isNaN(headingDeg) && !Float.isInfinite(headingDeg)) {
                this.headingDegrees = (float) GeoMath.normalizeDegrees(headingDeg);
            } else {
                this.headingDegrees = Float.NaN;
            }
        }

        /** @return true when the look changed */
        synchronized boolean setStale(boolean stale) {
            if (this.stale == stale) {
                return false;
            }
            this.stale = stale;
            applyColors();
            return true;
        }

        /** @return true when the look changed */
        synchronized boolean setManual(boolean manual, String badge) {
            String b = badge != null ? badge : "";
            if (this.manual == manual && this.badge.equals(b)) {
                return false;
            }
            this.manual = manual;
            this.badge = b;
            applyColors();
            return true;
        }

        private void applyColors() {
            // Blue for a current fix; grey (and fainter) for an old one.
            int solid = stale ? STALE_MARKER_COLOR : FRESH_MARKER_COLOR;
            int rgb = solid & 0x00FFFFFF;
            accFillPaint.setColor((stale ? 0x18000000 : 0x22000000) | rgb);
            accStrokePaint.setColor((stale ? 0x44000000 : 0x55000000) | rgb);
            conePaint.setColor((stale ? 0x33000000 : 0x44000000) | rgb);
            arrowFillPaint.setColor(solid);
            badgeFillPaint.setColor(solid);
            // A hand-set position is hollow: white inside, ringed in the marker colour.
            dotFillPaint.setColor(manual ? 0xFFFFFFFF : solid);
            dotStrokePaint.setColor(manual ? solid : 0xFFFFFFFF);
        }

        synchronized void updatePosition(LatLong pos, float accuracyMeters) {
            this.latLong = pos;
            this.accuracyMeters = accuracyMeters;
        }

        synchronized boolean setHeadingDegrees(float headingDeg) {
            if (Float.isNaN(headingDeg) || Float.isInfinite(headingDeg)) {
                return false;
            }
            float normalized = (float) GeoMath.normalizeDegrees(headingDeg);
            if (!Float.isNaN(this.headingDegrees)) {
                double diff = Math.abs(GeoMath.shortestSignedAngleDeltaDeg(this.headingDegrees, normalized));
                if (diff < 3.0) {
                    return false;
                }
            }
            this.headingDegrees = normalized;
            return true;
        }

        @Override
        public void draw(
                BoundingBox boundingBox,
                byte zoomLevel,
                org.mapsforge.core.graphics.Canvas canvas,
                Point topLeftPoint,
                Rotation rotation) {
            LatLong pos;
            float acc;
            float heading;
            boolean isManual;
            String badgeText;
            synchronized (this) {
                pos = this.latLong;
                acc = this.accuracyMeters;
                heading = this.headingDegrees;
                isManual = this.manual;
                badgeText = this.badge;
            }
            if (pos == null || displayModel == null) {
                return;
            }

            int tileSize = displayModel.getTileSize();
            long mapSize = MercatorProjection.getMapSize(zoomLevel, tileSize);
            double cx = MercatorProjection.longitudeToPixelX(pos.longitude, mapSize) - topLeftPoint.x;
            double cy = MercatorProjection.latitudeToPixelY(pos.latitude, mapSize) - topLeftPoint.y;

            float scale = displayModel.getScaleFactor();
            if (scale <= 0f) {
                scale = 1f;
            }
            float dotRadiusPx = GeoMath.locationMarkerRadiusDp(zoomLevel) * scale;

            float accuracyPx = 0f;
            if (acc > 0f) {
                double rawAccPx = MercatorProjection.metersToPixels(acc, pos.latitude, mapSize);
                accuracyPx = (float) Math.min(rawAccPx, 120.0 * scale);
            }

            double extent = Math.max(dotRadiusPx * 2.5, accuracyPx + 4.0);
            Rectangle canvasBounds = new Rectangle(0, 0, canvas.getWidth(), canvas.getHeight());
            if (!canvasBounds.intersectsCircle(cx, cy, extent)) {
                return;
            }

            int cxInt = (int) Math.round(cx);
            int cyInt = (int) Math.round(cy);

            if (accuracyPx > dotRadiusPx + 3f * scale) {
                int accInt = (int) Math.round(accuracyPx);
                canvas.drawCircle(cxInt, cyInt, accInt, accFillPaint);
                canvas.drawCircle(cxInt, cyInt, accInt, accStrokePaint);
            }

            if (!Float.isNaN(heading)) {
                double rad = Math.toRadians(heading);
                double coneLen = dotRadiusPx * 2.35;
                double coneHalfAngle = 0.42; // ~24 deg
                reusablePath.clear();
                reusablePath.moveTo((float) cx, (float) cy);
                reusablePath.lineTo(
                        (float) (cx + Math.sin(rad - coneHalfAngle) * coneLen),
                        (float) (cy - Math.cos(rad - coneHalfAngle) * coneLen));
                reusablePath.lineTo(
                        (float) (cx + Math.sin(rad + coneHalfAngle) * coneLen),
                        (float) (cy - Math.cos(rad + coneHalfAngle) * coneLen));
                reusablePath.close();
                canvas.drawPath(reusablePath, conePaint);

                double tipDist = dotRadiusPx * 1.60;
                double wingDist = dotRadiusPx * 0.98;
                double wingAngle = 0.62; // ~35.5 deg
                reusablePath.clear();
                reusablePath.moveTo(
                        (float) (cx + Math.sin(rad) * tipDist),
                        (float) (cy - Math.cos(rad) * tipDist));
                reusablePath.lineTo(
                        (float) (cx + Math.sin(rad - wingAngle) * wingDist),
                        (float) (cy - Math.cos(rad - wingAngle) * wingDist));
                reusablePath.lineTo(
                        (float) (cx + Math.sin(rad + wingAngle) * wingDist),
                        (float) (cy - Math.cos(rad + wingAngle) * wingDist));
                reusablePath.close();
                arrowStrokePaint.setStrokeWidth(Math.max(1.5f * scale, dotRadiusPx * 0.18f));
                canvas.drawPath(reusablePath, arrowFillPaint);
                canvas.drawPath(reusablePath, arrowStrokePaint);
            }

            float ring = isManual ? Math.max(2.5f * scale, dotRadiusPx * 0.36f)
                    : Math.max(1.8f * scale, dotRadiusPx * 0.22f);
            dotStrokePaint.setStrokeWidth(ring);
            int dotInt = Math.max(3, (int) Math.round(dotRadiusPx));
            canvas.drawCircle(cxInt, cyInt, dotInt, dotFillPaint);
            canvas.drawCircle(cxInt, cyInt, dotInt, dotStrokePaint);

            if (isManual && badgeText != null && !badgeText.isEmpty()) {
                float textSize = Math.max(10f * scale, dotRadiusPx * 1.1f);
                badgeFillPaint.setTextSize(textSize);
                badgeStrokePaint.setTextSize(textSize);
                badgeStrokePaint.setStrokeWidth(Math.max(2f * scale, textSize * 0.18f));
                int bx = (int) Math.round(cx + dotRadiusPx * 2.2);
                int by = (int) Math.round(cy + dotRadiusPx * 2.0);
                canvas.drawText(badgeText, bx, by, badgeStrokePaint);
                canvas.drawText(badgeText, bx, by, badgeFillPaint);
            }
        }
    }

    private static org.mapsforge.core.graphics.Bitmap createPinBitmap(int argb, float density) {
        float scale = Math.max(0.75f, density);
        int w = Math.max(18, Math.round(24f * scale));
        int h = Math.max(24, Math.round(32f * scale));
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = w * 0.5f;
        float cy = h * 0.34f;
        float outerR = w * 0.38f;
        float innerR = w * 0.15f;
        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, outerR + 1.5f * scale, p);
        p.setColor(argb);
        c.drawCircle(cx, cy, outerR, p);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, innerR, p);
        p.setColor(argb);
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(cx - outerR * 0.78f, cy + outerR * 0.45f);
        path.lineTo(cx + outerR * 0.78f, cy + outerR * 0.45f);
        path.lineTo(cx, h - Math.max(1f, scale));
        path.close();
        c.drawPath(path, p);
        return new AndroidBitmap(bmp);
    }

    private static org.mapsforge.core.graphics.Bitmap createSpotlightBitmap(String categoryKey, float density) {
        int bgColor;
        String label;
        if ("food_supplies".equals(categoryKey) || "convenience".equals(categoryKey)) {
            bgColor = 0xFF0F9D58;
            label = "F";
        } else if ("eat".equals(categoryKey)) {
            bgColor = 0xFFE8710A;
            label = "R";
        } else if ("station".equals(categoryKey)) {
            bgColor = 0xFF1A73E8;
            label = "S";
        } else if ("bus_stop".equals(categoryKey)) {
            bgColor = 0xFF00796B;
            label = "B";
        } else if ("emergency".equals(categoryKey)) {
            bgColor = 0xFFC62828;
            label = "+";
        } else if ("bookmarks".equals(categoryKey)) {
            bgColor = 0xFFF9A825;
            label = "\u2605";
        } else {
            bgColor = 0xFF5F6368;
            label = "\u2022";
        }

        float scale = Math.max(0.75f, density);
        int w = Math.max(20, Math.round(26f * scale));
        int h = Math.max(24, Math.round(32f * scale));
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = w * 0.5f;
        float cy = h * 0.37f;
        float r = w * 0.40f;

        p.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, r + 1.5f * scale, p);
        p.setColor(bgColor);
        c.drawCircle(cx, cy, r, p);

        android.graphics.Path tail = new android.graphics.Path();
        tail.moveTo(cx - r * 0.55f, cy + r * 0.65f);
        tail.lineTo(cx + r * 0.55f, cy + r * 0.65f);
        tail.lineTo(cx, h - Math.max(1f, scale));
        tail.close();
        c.drawPath(tail, p);

        Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        txt.setColor(0xFFFFFFFF);
        txt.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTextSize(11f * scale);
        Paint.FontMetrics fm = txt.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) * 0.5f;
        c.drawText(label, cx, baseline, txt);
        return new AndroidBitmap(bmp);
    }
}
