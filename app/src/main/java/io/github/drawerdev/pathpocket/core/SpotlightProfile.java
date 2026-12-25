// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure Java definition of demand-driven Spotlight categories and regional OSM tag profiles.
 * Decouples user-facing needs ("Restaurants", "Food &amp; Supplies", "Stations", "Bus stops", "Emergency")
 * from regional OSM tagging differences (Japan broad local-shop/Michi-no-Eki set vs. Global default).
 */
public final class SpotlightProfile {

    public static final String PROFILE_AUTO = "auto";
    public static final String PROFILE_JAPAN = "japan";
    public static final String PROFILE_GLOBAL = "global";

    public static final String CAT_FOOD_SUPPLIES = "food_supplies";
    public static final String CAT_EAT = "eat";
    public static final String CAT_STATION = "station";
    public static final String CAT_BUS_STOP = "bus_stop";
    public static final String CAT_EMERGENCY = "emergency";
    public static final String CAT_BOOKMARKS = "bookmarks";

    /** Old key for {@link #CAT_FOOD_SUPPLIES}, still accepted. */
    public static final String LEGACY_CONVENIENCE = "convenience";

    /**
     * Immutable OSM {@code key=value} rule used for tag matching and SQL pattern generation.
     */
    public static final class TagRule {
        public final String key;
        public final String value;

        public TagRule(String key, String value) {
            this.key = key;
            this.value = value;
        }

        public String toSqlLikePattern() {
            return "%" + key + "=" + value + "%";
        }

        public boolean matches(Map<String, String> tags) {
            if (tags == null) {
                return false;
            }
            String actual = tags.get(key);
            return actual != null && value.equals(actual.trim());
        }
    }

    private static final class CategorySpec {
        final List<TagRule> rules;
        final List<String> poiCategoryTitles;

        CategorySpec(List<TagRule> rules, List<String> poiCategoryTitles) {
            this.rules = Collections.unmodifiableList(rules);
            this.poiCategoryTitles = Collections.unmodifiableList(poiCategoryTitles);
        }
    }

    private static final String[] EATERIES = {
            "restaurant", "fast_food", "cafe", "pub", "bar", "food_court", "ice_cream"
    };

    private static final Map<String, CategorySpec> GLOBAL_SPECS = buildSpecs(false);
    private static final Map<String, CategorySpec> JAPAN_SPECS = buildSpecs(true);

    private SpotlightProfile() {
    }

    /**
     * Normalizes a raw profile preference string to {@link #PROFILE_AUTO}, {@link #PROFILE_JAPAN},
     * or {@link #PROFILE_GLOBAL}.
     */
    public static String normalizeSetting(String setting) {
        if (PROFILE_JAPAN.equals(setting)) {
            return PROFILE_JAPAN;
        }
        if (PROFILE_GLOBAL.equals(setting)) {
            return PROFILE_GLOBAL;
        }
        return PROFILE_AUTO;
    }

    /**
     * Resolves the effective tag profile ({@link #PROFILE_JAPAN} or {@link #PROFILE_GLOBAL})
     * from user setting, map/search coordinates, and device language.
     */
    public static String resolveEffectiveProfile(
            String setting,
            double centerLat,
            double centerLon,
            boolean isJapaneseLocale) {
        String normalized = normalizeSetting(setting);
        if (PROFILE_JAPAN.equals(normalized) || PROFILE_GLOBAL.equals(normalized)) {
            return normalized;
        }
        if (BookmarkItem.isValidCoordinate(centerLat, centerLon)
                && !(Math.abs(centerLat) < 1e-6 && Math.abs(centerLon) < 1e-6)) {
            if (isInsideJapanBounds(centerLat, centerLon)) {
                return PROFILE_JAPAN;
            }
            return PROFILE_GLOBAL;
        }
        return isJapaneseLocale ? PROFILE_JAPAN : PROFILE_GLOBAL;
    }

    public static boolean isInsideJapanBounds(double lat, double lon) {
        return lat >= 20.0 && lat <= 46.0 && lon >= 122.0 && lon <= 154.0;
    }

    /**
     * Maps legacy category keys ({@code convenience}, {@code station}, {@code bus_stop})
     * to current demand-based keys when needed.
     */
    public static String canonicalizeCategoryKey(String categoryKey) {
        if (categoryKey == null) {
            return null;
        }
        String trimmed = categoryKey.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (LEGACY_CONVENIENCE.equals(trimmed)) {
            return CAT_FOOD_SUPPLIES;
        }
        return trimmed;
    }

    public static List<TagRule> getTagRules(String categoryKey, String profile) {
        CategorySpec spec = getSpec(categoryKey, profile);
        return spec != null ? spec.rules : Collections.<TagRule>emptyList();
    }

    public static String[] getSqlTagPatterns(String categoryKey, String profile) {
        List<TagRule> rules = getTagRules(categoryKey, profile);
        String[] out = new String[rules.size()];
        for (int i = 0; i < rules.size(); i++) {
            out[i] = rules.get(i).toSqlLikePattern();
        }
        return out;
    }

    public static String[] getPoiCategoryTitles(String categoryKey, String profile) {
        CategorySpec spec = getSpec(categoryKey, profile);
        if (spec == null) {
            return new String[0];
        }
        return spec.poiCategoryTitles.toArray(new String[spec.poiCategoryTitles.size()]);
    }

    /**
     * Evaluates whether {@code tags} belongs to {@code categoryKey} under {@code profile}.
     */
    public static boolean matchesCategory(Map<String, String> tags, String categoryKey, String profile) {
        String key = canonicalizeCategoryKey(categoryKey);
        if (key == null) {
            return true;
        }
        if (CAT_BOOKMARKS.equals(key)) {
            return false;
        }
        if (tags == null || tags.isEmpty()) {
            return false;
        }

        CategorySpec spec = getSpec(key, profile);
        if (spec == null) {
            return true;
        }

        boolean matchedRule = false;
        for (int i = 0; i < spec.rules.size(); i++) {
            if (spec.rules.get(i).matches(tags)) {
                matchedRule = true;
                break;
            }
        }
        if (!matchedRule) {
            return false;
        }

        return !CAT_BUS_STOP.equals(key) || !isRailOnlyPlatformWithoutStationTag(tags);
    }

    /**
     * Additional strict filter applied to SQLite POI rows whose coarse {@code poi_categories}
     * match might otherwise include rail-only platforms.
     */
    public static boolean passesStrictCategoryCheck(Map<String, String> tags, String categoryKey) {
        return !CAT_BUS_STOP.equals(canonicalizeCategoryKey(categoryKey))
                || !isRailOnlyPlatformWithoutStationTag(tags);
    }

    /** Whether the place is somewhere to eat or drink. */
    public static boolean isEatery(Map<String, String> tags) {
        String amenity = val(tags, "amenity");
        for (int i = 0; i < EATERIES.length; i++) {
            if (EATERIES[i].equals(amenity)) {
                return true;
            }
        }
        return false;
    }

    /** The {@code SearchScorer.KIND_} value for a place with these tags. */
    public static int placeKind(Map<String, String> tags) {
        if (matchesCategory(tags, CAT_STATION, PROFILE_GLOBAL)) {
            return SearchScorer.KIND_STATION;
        }
        if (matchesCategory(tags, CAT_BUS_STOP, PROFILE_GLOBAL)) {
            return SearchScorer.KIND_BUS_STOP;
        }
        String highway = val(tags, "highway");
        if ("traffic_signals".equals(highway) || "motorway_junction".equals(highway)) {
            return SearchScorer.KIND_JUNCTION;
        }
        return SearchScorer.KIND_OTHER;
    }

    private static boolean isRailOnlyPlatformWithoutStationTag(Map<String, String> tags) {
        String pt = val(tags, "public_transport");
        if (!"platform".equals(pt)) {
            return false;
        }
        String railway = val(tags, "railway");
        String highway = val(tags, "highway");
        String amenity = val(tags, "amenity");
        String bus = val(tags, "bus");
        String tram = val(tags, "tram");
        if ("bus_stop".equals(highway) || "bus_station".equals(amenity)
                || "yes".equals(bus) || "yes".equals(tram)) {
            return false;
        }
        return !railway.isEmpty() || "yes".equals(val(tags, "train")) || railway.isEmpty();
    }

    private static CategorySpec getSpec(String categoryKey, String profile) {
        String key = canonicalizeCategoryKey(categoryKey);
        if (key == null) {
            return null;
        }
        Map<String, CategorySpec> table = PROFILE_JAPAN.equals(profile) ? JAPAN_SPECS : GLOBAL_SPECS;
        return table.get(key);
    }

    private static Map<String, CategorySpec> buildSpecs(boolean japan) {
        Map<String, CategorySpec> map = new LinkedHashMap<String, CategorySpec>();

        // 1. Food & Daily Supplies (need-based)
        List<TagRule> foodRules = new ArrayList<TagRule>();
        addRules(foodRules, "shop", new String[] {
                "convenience", "supermarket", "kiosk", "general", "grocery",
                "greengrocer", "bakery", "butcher", "seafood", "deli",
                "department_store", "variety_store", "chemist", "farm",
                "food", "beverages", "dairy", "mini_mart", "minimarket"
        });
        addRules(foodRules, "amenity", new String[] { "marketplace", "pharmacy" });
        if (japan) {
            addRules(foodRules, "shop", new String[] {
                    "rice", "tea", "confectionery", "alcohol",
                    "health_food", "frozen_food", "doityourself", "hardware",
                    "mall", "wholesale"
            });
            addRules(foodRules, "amenity", new String[] { "michinoeki" });
            addRules(foodRules, "services", new String[] { "michinoeki" });
            addRules(foodRules, "highway", new String[] { "services", "rest_area" });
        }
        List<String> foodTitles = new ArrayList<String>();
        addStrings(foodTitles, new String[] {
                "Convenience", "Supermarkets", "Bakery", "Butcher", "Greengrocer",
                "Beverages", "Department stores", "Marketplace", "Markets",
                "Kiosk", "Chemist", "Pharmacy", "General stores", "Farm shops",
                "Deli", "Seafood", "Variety stores", "Food", "Mall"
        });
        if (japan) {
            addStrings(foodTitles, new String[] { "Services", "Rest areas", "Do-it-yourself" });
        }
        map.put(CAT_FOOD_SUPPLIES, new CategorySpec(foodRules, dedupeStrings(foodTitles)));

        // 2. Stations
        List<TagRule> stationRules = new ArrayList<TagRule>();
        addRules(stationRules, "railway", new String[] { "station", "halt", "tram_stop" });
        addRules(stationRules, "station", new String[] { "subway", "light_rail", "monorail" });
        List<String> stationTitles = new ArrayList<String>();
        addStrings(stationTitles, new String[] {
                "Stations", "Railway stations", "Subway", "Tram", "Light rail", "Monorail"
        });
        map.put(CAT_STATION, new CategorySpec(stationRules, stationTitles));

        // 3. Bus stops
        List<TagRule> busRules = new ArrayList<TagRule>();
        addRules(busRules, "highway", new String[] { "bus_stop" });
        addRules(busRules, "amenity", new String[] { "bus_station" });
        addRules(busRules, "public_transport", new String[] { "platform" });
        List<String> busTitles = new ArrayList<String>();
        addStrings(busTitles, new String[] { "Bus stops", "Bus stations" });
        map.put(CAT_BUS_STOP, new CategorySpec(busRules, busTitles));

        // Restaurants
        List<TagRule> eatRules = new ArrayList<TagRule>();
        addRules(eatRules, "amenity", EATERIES);
        List<String> eatTitles = new ArrayList<String>();
        addStrings(eatTitles, new String[] {
                "Restaurants", "Fast food", "Cafes", "Pubs", "Bars", "Food courts", "Ice cream parlours"
        });
        map.put(CAT_EAT, new CategorySpec(eatRules, eatTitles));

        // 4. Emergency (Shelter / Water / Medical)
        List<TagRule> emergencyRules = new ArrayList<TagRule>();
        addRules(emergencyRules, "emergency", new String[] { "assembly_point", "shelter" });
        addRules(emergencyRules, "social_facility", new String[] { "shelter" });
        addRules(emergencyRules, "amenity", new String[] {
                "shelter", "drinking_water", "hospital", "clinic", "doctors",
                "pharmacy", "police", "fire_station", "school"
        });
        addRules(emergencyRules, "man_made", new String[] { "water_well", "water_tap" });
        addRules(emergencyRules, "leisure", new String[] { "park" });
        if (japan) {
            addRules(emergencyRules, "emergency", new String[] { "designated", "water_tank" });
            addRules(emergencyRules, "disaster", new String[] { "yes" });
            addRules(emergencyRules, "evacuation_center", new String[] { "yes" });
            addRules(emergencyRules, "amenity", new String[] { "community_centre", "townhall" });
            addRules(emergencyRules, "drinking_water", new String[] { "yes" });
        }
        List<String> emergencyTitles = new ArrayList<String>();
        addStrings(emergencyTitles, new String[] {
                "Bad weather shelters", "Shelters", "Drinking water sources",
                "Hospitals", "Clinics", "Pharmacy", "Police", "Fire stations",
                "School grounds", "Schools", "Emergency"
        });
        if (japan) {
            addStrings(emergencyTitles, new String[] { "Community centres", "Townhalls" });
        }
        map.put(CAT_EMERGENCY, new CategorySpec(emergencyRules, emergencyTitles));

        return Collections.unmodifiableMap(map);
    }

    private static void addRules(List<TagRule> dest, String key, String[] values) {
        for (int i = 0; i < values.length; i++) {
            dest.add(new TagRule(key, values[i]));
        }
    }

    private static void addStrings(List<String> dest, String[] items) {
        for (int i = 0; i < items.length; i++) {
            dest.add(items[i]);
        }
    }

    private static List<String> dedupeStrings(List<String> src) {
        Set<String> seen = new LinkedHashSet<String>(src);
        return new ArrayList<String>(seen);
    }

    private static String val(Map<String, String> tags, String key) {
        String v = tags.get(key);
        return v != null ? v.trim() : "";
    }
}
