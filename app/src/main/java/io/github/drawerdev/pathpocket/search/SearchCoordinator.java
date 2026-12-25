// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.search;

import android.content.Context;
import android.os.CancellationSignal;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.drawerdev.pathpocket.R;
import io.github.drawerdev.pathpocket.core.BookmarkItem;
import io.github.drawerdev.pathpocket.core.PlusCodeCodec;
import io.github.drawerdev.pathpocket.core.SearchScorer;
import io.github.drawerdev.pathpocket.core.SpotlightProfile;

public final class SearchCoordinator {
    public static final class SpotlightOutcome {
        public final List<SearchScorer.Candidate> candidates;
        public final int radiusTierUsed;
        public final double searchedRadiusMeters;
        public final boolean widened;

        public SpotlightOutcome(
                List<SearchScorer.Candidate> candidates,
                int radiusTierUsed,
                double searchedRadiusMeters,
                boolean widened) {
            this.candidates = candidates;
            this.radiusTierUsed = radiusTierUsed;
            this.searchedRadiusMeters = searchedRadiusMeters;
            this.widened = widened;
        }
    }

    /** Receives the results found so far while a long search goes on, on the searching thread. */
    public interface ProgressListener {
        void onPartial(List<SearchScorer.Candidate> candidates);
    }

    private SearchCoordinator() {
    }

    public static SpotlightOutcome searchSpotlight(
            Context context,
            String categoryKey,
            double centerLat,
            double centerLon,
            int limit,
            int requestedTier,
            CancellationSignal cancellationSignal) {
        if (SpotlightProfile.CAT_BOOKMARKS.equals(categoryKey)) {
            List<SearchScorer.Candidate> saved = searchAll(
                    context, "", categoryKey, centerLat, centerLon, limit, cancellationSignal);
            return new SpotlightOutcome(saved, Math.max(0, requestedTier), 0.0, false);
        }

        boolean hasPoiDb = PoiDbReader.hasAnyPoiDb(context);
        int tier = Math.max(0, Math.min(2, requestedTier));
        boolean widened = false;
        List<SearchScorer.Candidate> results = queryTier(
                context, hasPoiDb, categoryKey, centerLat, centerLon, limit, tier, cancellationSignal);
        if (results.isEmpty() && tier == 0 && (cancellationSignal == null || !cancellationSignal.isCanceled())) {
            tier = 1;
            widened = true;
            results = queryTier(
                    context, hasPoiDb, categoryKey, centerLat, centerLon, limit, tier, cancellationSignal);
        }
        double radiusMeters = hasPoiDb
                ? PoiDbReader.computeSearchRadiusMeters(tier)
                : MapFileSearcher.computeSearchRadiusMeters(centerLat, tier);
        return new SpotlightOutcome(results, tier, radiusMeters, widened);
    }

    private static List<SearchScorer.Candidate> queryTier(
            Context context,
            boolean hasPoiDb,
            String categoryKey,
            double centerLat,
            double centerLon,
            int limit,
            int tier,
            CancellationSignal cancellationSignal) {
        List<SearchScorer.Candidate> raw = hasPoiDb
                ? PoiDbReader.search(context, "", categoryKey, centerLat, centerLon, limit, tier, cancellationSignal)
                : MapFileSearcher.searchFallback(context, "", categoryKey, centerLat, centerLon, limit, tier, cancellationSignal);
        return SearchScorer.rank("", centerLat, centerLon, raw, limit);
    }

    public static List<SearchScorer.Candidate> searchAll(
            Context context,
            String query,
            String categoryKey,
            double centerLat,
            double centerLon,
            int limit
    ) {
        return searchAll(context, query, categoryKey, centerLat, centerLon, limit, null);
    }

    public static List<SearchScorer.Candidate> searchAll(
            Context context,
            String query,
            String categoryKey,
            double centerLat,
            double centerLon,
            int limit,
            CancellationSignal cancellationSignal
    ) {
        return searchAll(context, query, categoryKey, centerLat, centerLon, limit, cancellationSignal, null);
    }

    /** As above; {@code listener} (may be {@code null}) gets partial results of a .map search. */
    public static List<SearchScorer.Candidate> searchAll(
            final Context context,
            final String query,
            String categoryKey,
            final double centerLat,
            final double centerLon,
            final int limit,
            CancellationSignal cancellationSignal,
            final ProgressListener listener
    ) {
        final List<SearchScorer.Candidate> combined = new ArrayList<SearchScorer.Candidate>();
        boolean includeBookmarks = categoryKey == null || categoryKey.isEmpty() || "bookmarks".equals(categoryKey);
        boolean includePois = !"bookmarks".equals(categoryKey);

        PlusCodeCodec.ParsedCoordinate parsedCoord = PlusCodeCodec.parseLocationQuery(
                query, centerLat, centerLon, BookmarkItem.isValidCoordinate(centerLat, centerLon));
        SearchScorer.Candidate coordCandidate = null;
        if (parsedCoord != null && (categoryKey == null || categoryKey.isEmpty())) {
            String coordCat = context.getString(parsedCoord.plusCode
                    ? R.string.search_cat_plus_code
                    : R.string.search_cat_coordinates);
            String fullPlus = PlusCodeCodec.encode(parsedCoord.lat, parsedCoord.lon);
            String subtitle = parsedCoord.plusCode
                    ? String.format(Locale.US, "%.5f, %.5f", parsedCoord.lat, parsedCoord.lon)
                    : fullPlus;
            coordCandidate = new SearchScorer.Candidate(
                    "coord_" + parsedCoord.displayLabel,
                    parsedCoord.displayLabel,
                    coordCat,
                    parsedCoord.lat,
                    parsedCoord.lon,
                    false,
                    subtitle,
                    100
            );
        }

        if (coordCandidate != null) {
            // Exact coordinate / Plus Code lookup should resolve immediately without scanning .poi/.map.
            List<SearchScorer.Candidate> withCoord = new ArrayList<SearchScorer.Candidate>();
            withCoord.add(coordCandidate);
            return withCoord;
        }

        if (includeBookmarks) {
            String savedLabel = context.getString(R.string.chip_bookmarks);
            List<BookmarkItem> bookmarks = BookmarkStore.loadAll(context);
            for (int i = 0; i < bookmarks.size(); i++) {
                if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                    return combined;
                }
                BookmarkItem bm = bookmarks.get(i);
                combined.add(new SearchScorer.Candidate(
                        bm.getId(),
                        bm.getName(),
                        savedLabel,
                        bm.getLat(),
                        bm.getLon(),
                        true,
                        bm.getNote(),
                        0
                ));
            }
        }

        if (includePois && (cancellationSignal == null || !cancellationSignal.isCanceled())) {
            List<SearchScorer.Candidate> poiResults;
            if (PoiDbReader.hasAnyPoiDb(context)) {
                poiResults = PoiDbReader.search(
                        context,
                        query,
                        categoryKey,
                        centerLat,
                        centerLon,
                        limit,
                        cancellationSignal
                );
            } else if (query != null && !query.trim().isEmpty()) {
                ProgressListener withBookmarks = listener == null ? null : new ProgressListener() {
                    @Override
                    public void onPartial(List<SearchScorer.Candidate> found) {
                        List<SearchScorer.Candidate> all = new ArrayList<SearchScorer.Candidate>(combined);
                        all.addAll(found);
                        listener.onPartial(SearchScorer.rank(query, centerLat, centerLon, all, limit));
                    }
                };
                poiResults = MapFileSearcher.searchByWord(
                        context,
                        query.trim(),
                        categoryKey,
                        centerLat,
                        centerLon,
                        limit,
                        cancellationSignal,
                        withBookmarks
                );
            } else {
                poiResults = MapFileSearcher.searchFallback(
                        context,
                        query,
                        categoryKey,
                        centerLat,
                        centerLon,
                        limit,
                        cancellationSignal
                );
            }
            combined.addAll(poiResults);
        }

        return SearchScorer.rank(query, centerLat, centerLon, combined, limit);
    }
}
