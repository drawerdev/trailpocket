// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Holds the matches of a wide search in bounded memory: every exact name, the nearest other name
 * matches and the nearest matches by kind of place.
 */
public final class SearchCollector {

    public static final int MAX_NAME_MATCHES = 500;
    public static final int MAX_CATEGORY_MATCHES = 200;

    private static final class Entry {
        final SearchScorer.Candidate candidate;
        final double distance;

        Entry(SearchScorer.Candidate candidate, double distance) {
            this.candidate = candidate;
            this.distance = distance;
        }
    }

    /** Head is the farthest, so that it is the one dropped when full. */
    private static final Comparator<Entry> FARTHEST_FIRST = new Comparator<Entry>() {
        @Override
        public int compare(Entry a, Entry b) {
            return Double.compare(b.distance, a.distance);
        }
    };

    private final double centerLat;
    private final double centerLon;
    private final List<SearchScorer.Candidate> exact = new ArrayList<SearchScorer.Candidate>();
    private final PriorityQueue<Entry> names = new PriorityQueue<Entry>(16, FARTHEST_FIRST);
    private final PriorityQueue<Entry> categories = new PriorityQueue<Entry>(16, FARTHEST_FIRST);

    public SearchCollector(double centerLat, double centerLon) {
        this.centerLat = centerLat;
        this.centerLon = centerLon;
    }

    /** Takes a candidate with its {@link SearchScorer.Query#tier} value; non-matches are ignored. */
    public void add(SearchScorer.Candidate candidate, int tier) {
        if (tier == SearchScorer.TIER_NO_MATCH) {
            return;
        }
        if (tier == SearchScorer.TIER_EXACT) {
            exact.add(candidate);
            return;
        }
        boolean byCategory = tier == SearchScorer.TIER_CATEGORY;
        PriorityQueue<Entry> queue = byCategory ? categories : names;
        queue.add(new Entry(candidate,
                GeoMath.haversineMeters(centerLat, centerLon, candidate.getLat(), candidate.getLon())));
        if (queue.size() > (byCategory ? MAX_CATEGORY_MATCHES : MAX_NAME_MATCHES)) {
            queue.poll();
        }
    }

    public int size() {
        return exact.size() + names.size() + categories.size();
    }

    public List<SearchScorer.Candidate> items() {
        List<SearchScorer.Candidate> all = new ArrayList<SearchScorer.Candidate>(exact);
        for (Entry entry : names) {
            all.add(entry.candidate);
        }
        for (Entry entry : categories) {
            all.add(entry.candidate);
        }
        return all;
    }
}
