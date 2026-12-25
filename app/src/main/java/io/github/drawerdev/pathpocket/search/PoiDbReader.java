// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.search;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.poi.android.storage.AndroidPoiPersistenceManagerFactory;
import org.mapsforge.poi.storage.ExactMatchPoiCategoryFilter;
import org.mapsforge.poi.storage.PoiCategory;
import org.mapsforge.poi.storage.PoiCategoryFilter;
import org.mapsforge.poi.storage.PoiCategoryManager;
import org.mapsforge.poi.storage.PoiPersistenceManager;
import org.mapsforge.poi.storage.PointOfInterest;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.drawerdev.pathpocket.core.OsmPoiFormatter;
import io.github.drawerdev.pathpocket.core.SearchScorer;
import io.github.drawerdev.pathpocket.core.SpotlightProfile;
import io.github.drawerdev.pathpocket.data.AppPrefs;
import io.github.drawerdev.pathpocket.data.StorageLocator;

public final class PoiDbReader {
    private static final int MAX_SQL_ROWS = 150;

    private PoiDbReader() {
    }

    public static boolean hasAnyPoiDb(Context context) {
        return !StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_POIS, ".poi").isEmpty();
    }

    public static List<SearchScorer.Candidate> search(
            Context context,
            String query,
            String categoryFilterKey,
            double centerLat,
            double centerLon,
            int limit
    ) {
        return search(context, query, categoryFilterKey, centerLat, centerLon, limit, null);
    }

    public static double computeSearchRadiusMeters(int radiusTier) {
        if (radiusTier <= 0) {
            return 10000.0;
        }
        if (radiusTier == 1) {
            return 25000.0;
        }
        return 55000.0;
    }

    public static List<SearchScorer.Candidate> search(
            Context context,
            String query,
            String categoryFilterKey,
            double centerLat,
            double centerLon,
            int limit,
            CancellationSignal cancellationSignal
    ) {
        return search(context, query, categoryFilterKey, centerLat, centerLon, limit, -1, cancellationSignal);
    }

    public static List<SearchScorer.Candidate> search(
            Context context,
            String query,
            String categoryFilterKey,
            double centerLat,
            double centerLon,
            int limit,
            int radiusTier,
            CancellationSignal cancellationSignal
    ) {
        List<File> poiFiles = StorageLocator.listFilesWithExtension(context, StorageLocator.DIR_POIS, ".poi");
        if (poiFiles.isEmpty()) {
            return Collections.emptyList();
        }

        List<SearchScorer.Candidate> raw = new ArrayList<SearchScorer.Candidate>();
        String trimmedQuery = query == null ? "" : query.trim();
        String catKey = (categoryFilterKey != null && !categoryFilterKey.trim().isEmpty())
                ? categoryFilterKey.trim()
                : null;
        boolean preferJapanese = "ja".equals(Locale.getDefault().getLanguage());
        String profile = SpotlightProfile.resolveEffectiveProfile(
                AppPrefs.getSpotlightProfile(context), centerLat, centerLon, preferJapanese);

        for (int i = 0; i < poiFiles.size(); i++) {
            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                return Collections.emptyList();
            }
            File file = poiFiles.get(i);
            if (trimmedQuery.length() > 0 || catKey != null) {
                List<SearchScorer.Candidate> sqlMatches = queryBySqlProgressive(
                        file, trimmedQuery, catKey, profile, radiusTier, centerLat, centerLon, preferJapanese, cancellationSignal);
                if (!sqlMatches.isEmpty()) {
                    raw.addAll(sqlMatches);
                } else if (trimmedQuery.length() == 0 && catKey != null) {
                    raw.addAll(queryMapsforgePoi(
                            file, catKey, profile, radiusTier, centerLat, centerLon, preferJapanese, cancellationSignal));
                }
            } else {
                List<SearchScorer.Candidate> sqlMatches = queryBySqlProgressive(
                        file, "", null, profile, radiusTier, centerLat, centerLon, preferJapanese, cancellationSignal);
                if (!sqlMatches.isEmpty()) {
                    raw.addAll(sqlMatches);
                } else {
                    raw.addAll(queryMapsforgePoi(
                            file, null, profile, radiusTier, centerLat, centerLon, preferJapanese, cancellationSignal));
                }
            }
        }

        if (cancellationSignal != null && cancellationSignal.isCanceled()) {
            return Collections.emptyList();
        }
        return SearchScorer.rank(trimmedQuery, centerLat, centerLon, raw, limit);
    }

    private static List<SearchScorer.Candidate> queryMapsforgePoi(
            File poiFile,
            String categoryFilterKey,
            String profile,
            int radiusTier,
            double centerLat,
            double centerLon,
            boolean preferJapanese,
            CancellationSignal cancellationSignal
    ) {
        List<SearchScorer.Candidate> out = new ArrayList<SearchScorer.Candidate>();
        PoiPersistenceManager manager = null;
        try {
            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                return out;
            }
            manager = AndroidPoiPersistenceManagerFactory.getPoiPersistenceManager(poiFile.getAbsolutePath());
            if (manager == null) {
                return out;
            }
            double delta = categoryFilterKey != null
                    ? (radiusTier <= 0 ? 0.09 : (radiusTier == 1 ? 0.22 : 0.45))
                    : 0.35;
            BoundingBox bbox = boundingBoxAround(centerLat, centerLon, delta);

            PoiCategoryFilter filter = buildCategoryFilter(manager, categoryFilterKey, profile);
            if (categoryFilterKey != null && filter == null) {
                return out;
            }
            org.mapsforge.core.model.LatLong center = new org.mapsforge.core.model.LatLong(centerLat, centerLon);
            Collection<PointOfInterest> pois = manager.findInRect(bbox, filter, null, center, MAX_SQL_ROWS, true);
            if ((pois == null || pois.isEmpty()) && categoryFilterKey != null && radiusTier < 0) {
                if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                    return out;
                }
                bbox = boundingBoxAround(centerLat, centerLon, 0.45);
                pois = manager.findInRect(bbox, filter, null, center, MAX_SQL_ROWS, true);
            }
            if (pois != null) {
                for (PointOfInterest poi : pois) {
                    if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                        return out;
                    }
                    if (poi == null) {
                        continue;
                    }
                    String catTitle = poi.getCategory() != null ? poi.getCategory().getTitle() : "";
                    String name = poi.getName() != null ? poi.getName().trim() : "";
                    if (name.length() == 0) {
                        name = OsmPoiFormatter.synthesizeFallbackName(
                                Collections.<String, String>emptyMap(),
                                categoryFilterKey,
                                catTitle,
                                preferJapanese
                        );
                    }
                    if (name.length() == 0) {
                        continue;
                    }
                    out.add(new SearchScorer.Candidate(
                            "poi_" + poi.getId(),
                            name,
                            catTitle != null ? catTitle : "",
                            poi.getLatitude(),
                            poi.getLongitude(),
                            false
                    ));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (manager != null) {
                try {
                    manager.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    private static BoundingBox boundingBoxAround(double centerLat, double centerLon, double delta) {
        double minLat = Math.max(-85.0, centerLat - delta);
        double maxLat = Math.min(85.0, centerLat + delta);
        double minLon = Math.max(-180.0, centerLon - delta);
        double maxLon = Math.min(180.0, centerLon + delta);
        return new BoundingBox(minLat, minLon, maxLat, maxLon);
    }

    private static PoiCategoryFilter buildCategoryFilter(PoiPersistenceManager manager, String key, String profile) {
        if (key == null || key.length() == 0) {
            return null;
        }
        try {
            PoiCategoryManager catManager = manager.getCategoryManager();
            if (catManager == null) {
                return null;
            }
            ExactMatchPoiCategoryFilter filter = new ExactMatchPoiCategoryFilter();
            String[] candidates = categoryTitlesForKey(key, profile);
            int added = 0;
            for (int i = 0; i < candidates.length; i++) {
                try {
                    PoiCategory cat = catManager.getPoiCategoryByTitle(candidates[i]);
                    if (cat != null) {
                        filter.addCategory(cat);
                        added++;
                    }
                } catch (Throwable ignored) {
                }
            }
            return added > 0 ? filter : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String[] categoryTitlesForKey(String key, String profile) {
        return SpotlightProfile.getPoiCategoryTitles(key, profile);
    }

    private static String[] categoryTagPatternsForKey(String key, String profile) {
        return SpotlightProfile.getSqlTagPatterns(key, profile);
    }

    private static List<Integer> resolveExactCategoryIds(SQLiteDatabase db, String key, String profile) {
        String[] titles = categoryTitlesForKey(key, profile);
        if (titles.length == 0) {
            return Collections.emptyList();
        }
        Set<String> wanted = new HashSet<String>(titles.length);
        for (int i = 0; i < titles.length; i++) {
            wanted.add(titles[i].toLowerCase(Locale.US));
        }
        List<Integer> ids = new ArrayList<Integer>();
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT id, name FROM poi_categories", null);
            while (c.moveToNext()) {
                int id = c.getInt(0);
                String name = c.getString(1);
                if (name != null && wanted.contains(name.trim().toLowerCase(Locale.US))) {
                    ids.add(Integer.valueOf(id));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) {
                try {
                    c.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return ids;
    }

    /**
     * Direct SQLite progressive spatial query so Japanese substring search works on older
     * Android versions while scanning nearby tiles first before widening.
     */
    private static List<SearchScorer.Candidate> queryBySqlProgressive(
            File poiFile,
            String query,
            String categoryKey,
            String profile,
            int radiusTier,
            double centerLat,
            double centerLon,
            boolean preferJapanese,
            CancellationSignal cancellationSignal
    ) {
        List<SearchScorer.Candidate> out = new ArrayList<SearchScorer.Candidate>();
        SQLiteDatabase db = null;
        try {
            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                return out;
            }
            db = SQLiteDatabase.openDatabase(poiFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
            String table = findPoiDataTable(db);
            if (table == null || !tableExists(db, "poi_index")) {
                return out;
            }

            boolean isV2 = columnExists(db, "poi_index", "lat") && columnExists(db, "poi_index", "lon");
            boolean isV1 = !isV2
                    && columnExists(db, "poi_index", "minLat")
                    && columnExists(db, "poi_index", "maxLat")
                    && columnExists(db, "poi_index", "minLon")
                    && columnExists(db, "poi_index", "maxLon");
            if (!isV2 && !isV1) {
                return out;
            }

            boolean hasCategories = tableExists(db, "poi_category_map") && tableExists(db, "poi_categories");
            List<Integer> categoryIds = (hasCategories && categoryKey != null)
                    ? resolveExactCategoryIds(db, categoryKey, profile)
                    : Collections.<Integer>emptyList();
            String latExpr = isV2 ? "i.lat" : "((i.minLat + i.maxLat) * 0.5)";
            String lonExpr = isV2 ? "i.lon" : "((i.minLon + i.maxLon) * 0.5)";
            String bboxClause = isV2
                    ? "(i.lat BETWEEN ? AND ? AND i.lon BETWEEN ? AND ?)"
                    : "(i.maxLat >= ? AND i.minLat <= ? AND i.maxLon >= ? AND i.minLon <= ?)";

            boolean hasQuery = query != null && query.length() > 0;
            double[] deltas;
            if (hasQuery) {
                deltas = new double[] { 0.25, 1.0, -1.0 };
            } else if (radiusTier == 0) {
                deltas = new double[] { 0.04, 0.09 };
            } else if (radiusTier == 1) {
                deltas = new double[] { 0.22 };
            } else if (radiusTier >= 2) {
                deltas = new double[] { 0.50 };
            } else {
                deltas = new double[] { 0.05, 0.20, 0.50 };
            }
            int targetStopCount = hasQuery ? 10 : 25;
            SearchScorer.Query prepared = new SearchScorer.Query(query);
            String lookup = SearchScorer.lookupWord(query);

            Set<Long> seenIds = new HashSet<Long>();
            for (int stage = 0; stage < deltas.length; stage++) {
                if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                    return out;
                }
                if (stage > 0 && (hasQuery ? countMatches(prepared, out) : out.size()) >= targetStopCount) {
                    break;
                }
                double delta = deltas[stage];
                runSqlStage(
                        db, table, hasCategories, categoryIds, latExpr, lonExpr, bboxClause, delta,
                        lookup, categoryKey, profile, centerLat, centerLon, preferJapanese,
                        seenIds, out, cancellationSignal
                );
                if (!hasQuery && out.size() >= 15) {
                    break;
                }
            }
        } catch (OperationCanceledException ignored) {
            return Collections.emptyList();
        } catch (Throwable ignored) {
        } finally {
            if (db != null) {
                try {
                    db.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    private static int countMatches(SearchScorer.Query query, List<SearchScorer.Candidate> found) {
        int count = 0;
        for (int i = 0; i < found.size(); i++) {
            if (query.tier(found.get(i)) != SearchScorer.TIER_NO_MATCH) {
                count++;
            }
        }
        return count;
    }

    private static void runSqlStage(
            SQLiteDatabase db,
            String table,
            boolean hasCategories,
            List<Integer> categoryIds,
            String latExpr,
            String lonExpr,
            String bboxClause,
            double delta,
            String query,
            String categoryKey,
            String profile,
            double centerLat,
            double centerLon,
            boolean preferJapanese,
            Set<Long> seenIds,
            List<SearchScorer.Candidate> out,
            CancellationSignal cancellationSignal
    ) {
        StringBuilder sql = new StringBuilder();
        List<String> args = new ArrayList<String>();

        if (hasCategories) {
            sql.append("SELECT d.id, d.data, ").append(latExpr).append(", ").append(lonExpr)
                    .append(", COALESCE(MIN(c.name), '') ")
                    .append("FROM ").append(table).append(" d ")
                    .append("JOIN poi_index i ON d.id = i.id ")
                    .append("LEFT JOIN poi_category_map m ON d.id = m.id ")
                    .append("LEFT JOIN poi_categories c ON m.category = c.id ");
        } else {
            sql.append("SELECT d.id, d.data, ").append(latExpr).append(", ").append(lonExpr)
                    .append(", '' ")
                    .append("FROM ").append(table).append(" d ")
                    .append("JOIN poi_index i ON d.id = i.id ");
        }

        List<String> whereParts = new ArrayList<String>();
        if (delta > 0.0) {
            whereParts.add(bboxClause);
            args.add(Double.toString(Math.max(-85.0, centerLat - delta)));
            args.add(Double.toString(Math.min(85.0, centerLat + delta)));
            args.add(Double.toString(Math.max(-180.0, centerLon - delta)));
            args.add(Double.toString(Math.min(180.0, centerLon + delta)));
        }

        if (query != null && query.length() > 0) {
            whereParts.add("d.data LIKE ? ESCAPE '\\'");
            args.add("%" + escapeLike(query) + "%");
        }

        if (categoryKey != null && categoryKey.length() > 0) {
            String[] tagPatterns = categoryTagPatternsForKey(categoryKey, profile);
            StringBuilder catExpr = new StringBuilder();
            if (!categoryIds.isEmpty()) {
                catExpr.append("m.category IN (");
                for (int i = 0; i < categoryIds.size(); i++) {
                    if (i > 0) {
                        catExpr.append(',');
                    }
                    catExpr.append(categoryIds.get(i).intValue());
                }
                catExpr.append(')');
            }
            for (int i = 0; i < tagPatterns.length; i++) {
                if (catExpr.length() > 0) {
                    catExpr.append(" OR ");
                }
                catExpr.append("d.data LIKE ? ESCAPE '\\'");
                args.add(tagPatterns[i]);
            }
            if (catExpr.length() > 0) {
                whereParts.add("(" + catExpr.toString() + ")");
            }
        }

        if (!whereParts.isEmpty()) {
            sql.append("WHERE ");
            for (int i = 0; i < whereParts.size(); i++) {
                if (i > 0) {
                    sql.append(" AND ");
                }
                sql.append(whereParts.get(i));
            }
            sql.append(' ');
        }

        if (hasCategories) {
            sql.append("GROUP BY d.id ");
        }

        sql.append("ORDER BY ((").append(latExpr).append(" - ?) * (").append(latExpr).append(" - ?) + (")
                .append(lonExpr).append(" - ?) * (").append(lonExpr).append(" - ?)) ASC ");
        sql.append("LIMIT ").append(MAX_SQL_ROWS);

        String latStr = Double.toString(centerLat);
        String lonStr = Double.toString(centerLon);
        args.add(latStr);
        args.add(latStr);
        args.add(lonStr);
        args.add(lonStr);

        Cursor cursor = null;
        try {
            cursor = db.rawQuery(sql.toString(), args.toArray(new String[args.size()]), cancellationSignal);
            while (cursor.moveToNext()) {
                if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                    return;
                }
                long id = cursor.getLong(0);
                if (!seenIds.add(Long.valueOf(id))) {
                    continue;
                }
                String data = cursor.getString(1);
                double lat = cursor.getDouble(2);
                double lon = cursor.getDouble(3);
                String catName = cursor.getString(4);
                Map<String, String> tags = OsmPoiFormatter.parseRawTagLines(data);
                if (!SpotlightProfile.passesStrictCategoryCheck(tags, categoryKey)) {
                    continue;
                }
                OsmPoiFormatter.PoiSummary summary = OsmPoiFormatter.formatSummary(
                        tags, categoryKey, catName, preferJapanese);
                if (summary.displayName.length() > 0) {
                    String catDisplay = summary.localizedCategory.length() > 0
                            ? summary.localizedCategory
                            : (catName != null ? catName : "");
                    out.add(new SearchScorer.Candidate(
                            "sql_" + id,
                            summary.displayName,
                            catDisplay,
                            lat,
                            lon,
                            false,
                            summary.badges,
                            summary.priorityBias,
                            SpotlightProfile.placeKind(tags),
                            summary.originalName
                    ));
                }
            }
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String findPoiDataTable(SQLiteDatabase db) {
        if (tableExists(db, "poi_data")) {
            return "poi_data";
        }
        return null;
    }

    private static boolean columnExists(SQLiteDatabase db, String table, String column) {
        Cursor c = null;
        try {
            c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
            int nameIdx = c.getColumnIndex("name");
            while (c.moveToNext()) {
                if (nameIdx >= 0 && column.equals(c.getString(nameIdx))) {
                    return true;
                }
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private static boolean tableExists(SQLiteDatabase db, String name) {
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1", new String[] { name });
            return c.moveToFirst();
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    public static OsmPoiFormatter.PoiSummary formatRawTagSummary(
            String rawData,
            String categoryKey,
            String fallbackCategoryTitle,
            boolean preferJapanese) {
        return OsmPoiFormatter.formatSummary(
                OsmPoiFormatter.parseRawTagLines(rawData),
                categoryKey,
                fallbackCategoryTitle,
                preferJapanese
        );
    }
}
