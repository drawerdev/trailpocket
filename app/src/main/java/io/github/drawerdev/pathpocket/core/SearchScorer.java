// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Ranks offline POI and bookmark search candidates by text match quality, bookmark priority, and distance.
 */
public final class SearchScorer {

    /**
     * Immutable search candidate representing a POI or saved bookmark.
     */
    public static final class Candidate {
        private final String id;
        private final String name;
        private final String category;
        private final double lat;
        private final double lon;
        private final boolean isBookmark;
        private final String subtitleExtra;
        private final int priorityBias;

        /**
         * Creates a new immutable {@link Candidate}.
         *
         * @param id         unique identifier ({@code null} normalized to {@code ""})
         * @param name       display name ({@code null} normalized to {@code ""})
         * @param category   category or tag label ({@code null} normalized to {@code ""})
         * @param lat        latitude in degrees
         * @param lon        longitude in degrees
         * @param isBookmark whether this candidate originates from user bookmarks
         */
        public Candidate(
                String id,
                String name,
                String category,
                double lat,
                double lon,
                boolean isBookmark) {
            this(id, name, category, lat, lon, isBookmark, "", 0);
        }

        /**
         * Creates a new immutable {@link Candidate} with optional utility badges and priority bias.
         *
         * @param id            unique identifier
         * @param name          display name
         * @param category      category or tag label
         * @param lat           latitude in degrees
         * @param lon           longitude in degrees
         * @param isBookmark    whether this candidate originates from user bookmarks
         * @param subtitleExtra optional OSM utility badges or bookmark note ({@code null} normalized to {@code ""})
         * @param priorityBias  relative ordering bias within the same match tier (default {@code 0})
         */
        public Candidate(
                String id,
                String name,
                String category,
                double lat,
                double lon,
                boolean isBookmark,
                String subtitleExtra,
                int priorityBias) {
            this.id = id != null ? id : "";
            this.name = name != null ? name : "";
            this.category = category != null ? category : "";
            this.lat = lat;
            this.lon = lon;
            this.isBookmark = isBookmark;
            this.subtitleExtra = subtitleExtra != null ? subtitleExtra : "";
            this.priorityBias = priorityBias;
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getCategory() {
            return category;
        }

        public double getLat() {
            return lat;
        }

        public double getLon() {
            return lon;
        }

        public boolean isBookmark() {
            return isBookmark;
        }

        public String getSubtitleExtra() {
            return subtitleExtra;
        }

        public int getPriorityBias() {
            return priorityBias;
        }
    }

    private static final int TIER_EXACT = 4;
    private static final int TIER_PREFIX = 3;
    private static final int TIER_SUBSTRING = 2;
    private static final int TIER_CATEGORY = 1;
    private static final int TIER_NO_MATCH = 0;

    private static final class ScoredEntry {
        final Candidate candidate;
        final int tier;
        final double distanceMeters;

        ScoredEntry(Candidate candidate, int tier, double distanceMeters) {
            this.candidate = candidate;
            this.tier = tier;
            this.distanceMeters = distanceMeters;
        }
    }

    private SearchScorer() {
    }

    /**
     * Ranks matching candidates according to:
     * exact match &gt; prefix match &gt; substring match &gt; category match &gt; bookmark boost &gt; closer distance.
     *
     * <p>When {@code query} is {@code null} or blank, all candidates are retained and sorted by
     * bookmark status followed by distance from {@code (centerLat, centerLon)}.
     *
     * @param query      search query string (ASCII case-insensitive, NFKC-normalized for Japanese/full-width)
     * @param centerLat  reference latitude in degrees
     * @param centerLon  reference longitude in degrees
     * @param candidates input candidates
     * @param limit      maximum number of results to return
     * @return sorted list of matching {@link Candidate} objects up to {@code limit}
     */
    public static List<Candidate> rank(
            String query,
            double centerLat,
            double centerLon,
            List<Candidate> candidates,
            int limit) {
        if (candidates == null || candidates.isEmpty() || limit <= 0) {
            return Collections.emptyList();
        }

        String normalizedQuery = normalize(query);
        boolean hasQuery = !normalizedQuery.isEmpty();

        List<ScoredEntry> entries = new ArrayList<ScoredEntry>(candidates.size());
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            if (candidate == null) {
                continue;
            }
            int tier;
            if (!hasQuery) {
                tier = TIER_SUBSTRING;
            } else {
                tier = computeMatchTier(normalizedQuery, candidate);
                if (tier == TIER_NO_MATCH) {
                    continue;
                }
            }
            double dist = GeoMath.haversineMeters(
                    centerLat, centerLon, candidate.getLat(), candidate.getLon());
            if (Double.isNaN(dist)) {
                dist = Double.MAX_VALUE;
            }
            entries.add(new ScoredEntry(candidate, tier, dist));
        }

        Collections.sort(entries, new Comparator<ScoredEntry>() {
            @Override
            public int compare(ScoredEntry a, ScoredEntry b) {
                if (a.tier != b.tier) {
                    return Integer.compare(b.tier, a.tier);
                }
                if (a.candidate.getPriorityBias() != b.candidate.getPriorityBias()) {
                    return Integer.compare(b.candidate.getPriorityBias(), a.candidate.getPriorityBias());
                }
                if (a.candidate.isBookmark() != b.candidate.isBookmark()) {
                    return a.candidate.isBookmark() ? -1 : 1;
                }
                int distCmp = Double.compare(a.distanceMeters, b.distanceMeters);
                if (distCmp != 0) {
                    return distCmp;
                }
                int nameCmp = a.candidate.getName().compareTo(b.candidate.getName());
                if (nameCmp != 0) {
                    return nameCmp;
                }
                return a.candidate.getId().compareTo(b.candidate.getId());
            }
        });

        int count = Math.min(limit, entries.size());
        List<Candidate> result = new ArrayList<Candidate>(count);
        for (int i = 0; i < count; i++) {
            result.add(entries.get(i).candidate);
        }
        return Collections.unmodifiableList(result);
    }

    private static int computeMatchTier(String normalizedQuery, Candidate candidate) {
        String normalizedName = normalize(candidate.getName());
        if (!normalizedName.isEmpty()) {
            if (normalizedName.equals(normalizedQuery)) {
                return TIER_EXACT;
            }
            if (normalizedName.startsWith(normalizedQuery)) {
                return TIER_PREFIX;
            }
            if (normalizedName.contains(normalizedQuery)) {
                return TIER_SUBSTRING;
            }
        }
        String normalizedCategory = normalize(candidate.getCategory());
        if (!normalizedCategory.isEmpty() && normalizedCategory.contains(normalizedQuery)) {
            return TIER_CATEGORY;
        }
        return TIER_NO_MATCH;
    }

    static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String trimmed = input.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String nfkc = Normalizer.normalize(trimmed, Normalizer.Form.NFKC);
        return nfkc.toLowerCase(Locale.ROOT);
    }
}
