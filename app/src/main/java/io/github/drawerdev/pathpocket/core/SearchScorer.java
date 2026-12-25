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

    /** What a candidate is, where the query handling or the ordering depends on it. */
    public static final int KIND_OTHER = 0;
    public static final int KIND_STATION = 1;
    public static final int KIND_BUS_STOP = 2;
    /** A line of road; listed after points and areas. */
    public static final int KIND_ROAD = 3;
    /** A named intersection or motorway exit; listed after shops and facilities. */
    public static final int KIND_JUNCTION = 4;

    /** An exact name farther than this, other than a station, counts only as a beginning. */
    private static final double FAR_EXACT_METERS = 10000.0;

    private static final double SAME_STATION_METERS = 400.0;

    /** Words a user may add to a stop name: "\u25cb\u25cb\u99c5", "xx bus stop" (normalized). */
    private static final String[] STOP_SUFFIXES = {
            "\u30d0\u30b9\u505c", "\u505c\u7559\u6240", "\u99c5", "\u3048\u304d", "busstop", "station"
    };
    private static final int[] STOP_SUFFIX_KINDS = {
            KIND_BUS_STOP, KIND_BUS_STOP, KIND_STATION, KIND_STATION, KIND_BUS_STOP, KIND_STATION
    };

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
        private final int kind;
        private final String originalName;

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
            this(id, name, category, lat, lon, isBookmark, subtitleExtra, priorityBias, KIND_OTHER);
        }

        /** As above, with one of the {@code KIND_} values. */
        public Candidate(
                String id,
                String name,
                String category,
                double lat,
                double lon,
                boolean isBookmark,
                String subtitleExtra,
                int priorityBias,
                int kind) {
            this(id, name, category, lat, lon, isBookmark, subtitleExtra, priorityBias, kind, "");
        }

        /**
         * As above, with the name in the place's own language when {@code name} is another one,
         * so that a word matches either.
         */
        public Candidate(
                String id,
                String name,
                String category,
                double lat,
                double lon,
                boolean isBookmark,
                String subtitleExtra,
                int priorityBias,
                int kind,
                String originalName) {
            this.originalName = originalName != null ? originalName : "";
            this.kind = kind;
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

        public String getOriginalName() {
            return originalName;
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

        /** The original name, when there is one, before {@link #getSubtitleExtra()}. */
        public String getExtraWithOriginalName() {
            if (originalName.isEmpty()) {
                return subtitleExtra;
            }
            return subtitleExtra.isEmpty() ? originalName : originalName + " • " + subtitleExtra;
        }

        public int getPriorityBias() {
            return priorityBias;
        }

        public int getKind() {
            return kind;
        }
    }

    public static final int TIER_EXACT = 4;
    private static final int TIER_PREFIX = 3;
    private static final int TIER_SUBSTRING = 2;
    public static final int TIER_CATEGORY = 1;
    public static final int TIER_NO_MATCH = 0;

    /** A search word prepared once, so that many candidates can be tested one by one. */
    public static final class Query {
        private final String full;
        private final String stripped;
        private final int strippedKind;
        /** The word is part of the name of a kind of place, so matches are listed nearest first. */
        private final boolean kindWord;

        public Query(String query) {
            this.full = normalize(query);
            String rest = "";
            int kind = KIND_OTHER;
            for (int i = 0; i < STOP_SUFFIXES.length; i++) {
                if (full.endsWith(STOP_SUFFIXES[i])) {
                    rest = full.substring(0, full.length() - STOP_SUFFIXES[i].length());
                    kind = STOP_SUFFIX_KINDS[i];
                    break;
                }
            }
            this.stripped = rest;
            this.strippedKind = kind;
            this.kindWord = !full.isEmpty() && !OsmPoiFormatter.labelledTags(full).isEmpty();
        }

        /** The normalized word every name match contains. */
        String shortestWord() {
            return stripped.isEmpty() ? full : stripped;
        }

        public boolean isEmpty() {
            return full.isEmpty();
        }

        /** Match quality of one candidate; {@link #TIER_NO_MATCH} when it does not match. */
        public int tier(Candidate candidate) {
            int tier = tierOf(candidate.getName(), candidate.getKind());
            if (!candidate.getOriginalName().isEmpty()) {
                tier = Math.max(tier, tierOf(candidate.getOriginalName(), candidate.getKind()));
            }
            if (tier == TIER_NO_MATCH && normalize(candidate.getCategory()).contains(full)) {
                tier = TIER_CATEGORY;
            }
            return tier;
        }

        private int tierOf(String written, int kind) {
            String name = normalize(written);
            int tier = nameTier(full, name);
            if (!stripped.isEmpty() && kind == strippedKind) {
                tier = Math.max(tier, nameTier(stripped, name));
            }
            return tier;
        }
    }

    /**
     * The word to look up in a database: {@code query} without a trailing "station" or "bus stop"
     * word, or {@code query} itself when there is nothing to take off.
     */
    public static String lookupWord(String query) {
        if (query == null) {
            return "";
        }
        String trimmed = query.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        String[] written = { "\u30d0\u30b9\u505c", "\u505c\u7559\u6240", "\u99c5", "\u3048\u304d",
                "bus stop", "station" };
        for (int i = 0; i < written.length; i++) {
            if (lower.endsWith(written[i])) {
                String rest = trimmed.substring(0, trimmed.length() - written[i].length()).trim();
                return rest.isEmpty() ? trimmed : rest;
            }
        }
        return trimmed;
    }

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

        Query prepared = new Query(query);
        final boolean hasQuery = !prepared.isEmpty();
        final boolean nearestFirst = hasQuery && prepared.kindWord;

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
                tier = prepared.tier(candidate);
                if (tier == TIER_NO_MATCH) {
                    continue;
                }
            }
            double dist = GeoMath.haversineMeters(
                    centerLat, centerLon, candidate.getLat(), candidate.getLon());
            if (Double.isNaN(dist)) {
                dist = Double.MAX_VALUE;
            }
            if (hasQuery) {
                if (prepared.kindWord) {
                    tier = TIER_SUBSTRING;
                } else if (tier == TIER_EXACT && dist > FAR_EXACT_METERS
                        && candidate.getKind() != KIND_STATION) {
                    tier = TIER_PREFIX;
                }
            }
            entries.add(new ScoredEntry(candidate, tier, dist));
        }

        Collections.sort(entries, new Comparator<ScoredEntry>() {
            @Override
            public int compare(ScoredEntry a, ScoredEntry b) {
                boolean aRoad = a.candidate.getKind() == KIND_ROAD;
                if (aRoad != (b.candidate.getKind() == KIND_ROAD)) {
                    return aRoad ? 1 : -1;
                }
                if (a.tier != b.tier) {
                    return Integer.compare(b.tier, a.tier);
                }
                boolean aJunction = a.candidate.getKind() == KIND_JUNCTION;
                if (hasQuery && aJunction != (b.candidate.getKind() == KIND_JUNCTION)) {
                    return aJunction ? 1 : -1;
                }
                if (!nearestFirst && a.candidate.getPriorityBias() != b.candidate.getPriorityBias()) {
                    return Integer.compare(b.candidate.getPriorityBias(), a.candidate.getPriorityBias());
                }
                if (a.candidate.isBookmark() != b.candidate.isBookmark()) {
                    return a.candidate.isBookmark() ? -1 : 1;
                }
                boolean aStation = a.candidate.getKind() == KIND_STATION;
                if (hasQuery && !nearestFirst && aStation != (b.candidate.getKind() == KIND_STATION)) {
                    return aStation ? -1 : 1;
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

        List<Candidate> result = new ArrayList<Candidate>(Math.min(limit, entries.size()));
        for (int i = 0; i < entries.size() && result.size() < limit; i++) {
            Candidate candidate = entries.get(i).candidate;
            if (!isRepeatedStop(candidate, result)) {
                result.add(candidate);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * A station often has a point per operator and a bus stop one per side of the road; the best
     * ranked one stands for all of them.
     */
    private static boolean isRepeatedStop(Candidate candidate, List<Candidate> accepted) {
        if (candidate.getKind() != KIND_STATION && candidate.getKind() != KIND_BUS_STOP) {
            return false;
        }
        String name = normalize(candidate.getName());
        for (int i = 0; i < accepted.size(); i++) {
            Candidate other = accepted.get(i);
            if (other.getKind() == candidate.getKind()
                    && GeoMath.haversineMeters(candidate.getLat(), candidate.getLon(),
                            other.getLat(), other.getLon()) <= SAME_STATION_METERS
                    && name.equals(normalize(other.getName()))) {
                return true;
            }
        }
        return false;
    }

    private static int nameTier(String normalizedQuery, String normalizedName) {
        if (normalizedName.equals(normalizedQuery)) {
            return TIER_EXACT;
        }
        if (normalizedName.startsWith(normalizedQuery)) {
            return TIER_PREFIX;
        }
        return normalizedName.contains(normalizedQuery) ? TIER_SUBSTRING : TIER_NO_MATCH;
    }

    /**
     * NFKC and lower case, ignoring spaces, middle dots, hyphens and apostrophes, with small ke
     * read as ke. A text made only of ignored marks is kept as it is.
     */
    static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String trimmed = input.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        boolean stable = true;
        for (int i = 0; stable && i < trimmed.length(); i++) {
            stable = isNfkcStable(trimmed.charAt(i));
        }
        String folded = (stable ? trimmed : Normalizer.normalize(trimmed, Normalizer.Form.NFKC))
                .toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(folded.length());
        for (int i = 0; i < folded.length(); i++) {
            char c = folded.charAt(i);
            if (!isIgnored(c)) {
                sb.append(fold(c));
            }
        }
        return sb.length() > 0 ? sb.toString() : folded;
    }

    /**
     * Characters NFKC leaves alone (the ideographic space only turns into another ignored space):
     * ASCII, kana, unified ideographs and a few marks.
     */
    static boolean isNfkcStable(char c) {
        return c < 0x7f
                || (c >= 0x4e00 && c <= 0x9fff)
                || (c >= 0x30a1 && c <= 0x30fe)
                || (c >= 0x3041 && c <= 0x3096)
                || c == 0x309d || c == 0x309e
                || (c >= 0x3000 && c <= 0x3003)
                || (c >= 0x3005 && c <= 0x3007)
                || c == 0x2010 || (c >= 0x2012 && c <= 0x2015)
                || c == 0x2018 || c == 0x2019 || c == 0x2212;
    }

    static boolean isIgnored(char c) {
        switch (c) {
            case '\u30fb':
            case '-':
            case '\u2010':
            case '\u2011':
            case '\u2012':
            case '\u2013':
            case '\u2014':
            case '\u2212':
            case '\'':
            case '\u2018':
            case '\u2019':
                return true;
            default:
                return Character.isWhitespace(c) || Character.isSpaceChar(c);
        }
    }

    /** ASCII lower case, and small ke read as ke. */
    static char fold(char c) {
        if (c >= 'A' && c <= 'Z') {
            return (char) (c + ('a' - 'A'));
        }
        return c == '\u30f6' ? '\u30b1' : c;
    }
}
