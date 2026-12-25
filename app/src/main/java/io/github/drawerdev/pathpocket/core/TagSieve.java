// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.mapsforge.core.model.Tag;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A cheap first test of a map object's raw tags for a word search, so that only possible matches
 * are formatted and ranked. It may let through more than matches, never less.
 */
public final class TagSieve {

    private final String needle;
    private final Map<String, Set<String>> kinds;
    private final boolean passToilets;
    private final boolean passAll;

    public TagSieve(String query, String categoryKey, boolean preferJapanese) {
        needle = new SearchScorer.Query(query).shortestWord();
        kinds = OsmPoiFormatter.labelledTags(needle);
        // Nameless toilets get marks added to their label.
        String toilets = preferJapanese ? "\u516c\u8846\u30c8\u30a4\u30ec" : "Public Toilet";
        passToilets = SearchScorer.normalize(toilets + " [\u267f] [24h]").contains(needle)
                || SearchScorer.normalize(toilets + " [24h]").contains(needle);
        String fallback = OsmPoiFormatter.synthesizeFallbackName(
                Collections.<String, String>emptyMap(), categoryKey, preferJapanese);
        // A word of ignored marks only cannot be scanned for.
        passAll = needle.isEmpty() || isIgnored(needle.charAt(0))
                || SearchScorer.normalize(fallback).contains(needle);
    }

    public boolean passes(List<Tag> tags) {
        if (passAll) {
            return true;
        }
        for (int i = 0; i < tags.size(); i++) {
            Tag tag = tags.get(i);
            if (tag == null || tag.key == null || tag.value == null) {
                continue;
            }
            Set<String> values = kinds.get(tag.key);
            if (values != null && values.contains(tag.value.trim())) {
                return true;
            }
            switch (tag.key) {
                case "amenity":
                    if (passToilets && "toilets".equals(tag.value.trim())) {
                        return true;
                    }
                    // fall through: an unlisted kind is shown by its raw value
                case "shop":
                case "highway":
                case "name":
                case "name:ja":
                case "name:en":
                case "int_name":
                case "alt_name":
                case "brand":
                case "ref":
                    if (contains(tag.value, needle)) {
                        return true;
                    }
                    break;
                default:
                    break;
            }
        }
        return false;
    }

    /** Same answer as {@code normalize(value).contains(word)}, mostly without making a string. */
    static boolean contains(String value, String word) {
        int length = value.length();
        for (int i = 0; i < length; i++) {
            if (!SearchScorer.isNfkcStable(value.charAt(i))) {
                return SearchScorer.normalize(value).contains(word);
            }
        }
        for (int start = 0; start < length; start++) {
            int at = 0;
            for (int i = start; i < length; i++) {
                char c = value.charAt(i);
                if (isIgnored(c)) {
                    continue;
                }
                if (SearchScorer.fold(c) != word.charAt(at)) {
                    break;
                }
                if (++at == word.length()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isIgnored(char c) {
        return SearchScorer.isIgnored(c);
    }
}
