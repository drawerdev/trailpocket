// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure Java formatter for OpenStreetMap POI/Way tags: localized display naming,
 * nameless survival/utility fallback synthesis, category classification, and utility badges.
 */
public final class OsmPoiFormatter {

    public static final class PoiSummary {
        public final String displayName;
        public final String badges;
        public final String localizedCategory;
        public final int priorityBias;
        public final boolean synthesizedName;
        /** The name in the place's own language where it differs from the one shown, else "". */
        public final String originalName;

        public PoiSummary(
                String displayName,
                String badges,
                String localizedCategory,
                int priorityBias,
                boolean synthesizedName) {
            this(displayName, badges, localizedCategory, priorityBias, synthesizedName, "");
        }

        PoiSummary(
                String displayName,
                String badges,
                String localizedCategory,
                int priorityBias,
                boolean synthesizedName,
                String originalName) {
            this.originalName = originalName != null ? originalName : "";
            this.displayName = displayName != null ? displayName : "";
            this.badges = badges != null ? badges : "";
            this.localizedCategory = localizedCategory != null ? localizedCategory : "";
            this.priorityBias = priorityBias;
            this.synthesizedName = synthesizedName;
        }
    }

    /** Tag under which a map reader puts the original name when another one is shown. */
    public static final String ORIGINAL_NAME = "pp:original_name";

    private static final Map<String, String[]> TAG_LABELS = buildTagLabels();

    private OsmPoiFormatter() {
    }

    private static Map<String, String[]> buildTagLabels() {
        Map<String, String[]> m = new LinkedHashMap<String, String[]>();
        // Transport / Transit
        putLabel(m, "railway=station", "\u99c5", "Station");
        putLabel(m, "railway=halt", "\u99c5", "Station");
        putLabel(m, "railway=tram_stop", "\u96fb\u505c", "Tram Stop");
        putLabel(m, "station=subway", "\u5730\u4e0b\u9244\u99c5", "Subway Station");
        putLabel(m, "highway=bus_stop", "\u30d0\u30b9\u505c", "Bus Stop");
        putLabel(m, "amenity=bus_station", "\u30d0\u30b9\u30bf\u30fc\u30df\u30ca\u30eb", "Bus Station");
        putLabel(m, "public_transport=station", "\u4ea4\u901a\u99c5", "Transit Station");
        putLabel(m, "public_transport=platform", "\u4e57\u308a\u5834", "Transit Stop");
        putLabel(m, "amenity=ferry_terminal", "\u30d5\u30a7\u30ea\u30fc\u4e57\u5834", "Ferry Terminal");
        putLabel(m, "amenity=taxi", "\u30bf\u30af\u30b7\u30fc\u4e57\u5834", "Taxi Stand");
        putLabel(m, "aerialway=station", "\u30ed\u30fc\u30d7\u30a6\u30a7\u30a4\u99c5", "Cable Car Station");
        putLabel(m, "aeroway=aerodrome", "\u7a7a\u6e2f", "Airport");
        // Food & Daily Supplies
        putLabel(m, "shop=convenience", "\u30b3\u30f3\u30d3\u30cb", "Convenience Store");
        putLabel(m, "shop=supermarket", "\u30b9\u30fc\u30d1\u30fc", "Supermarket");
        putLabel(m, "shop=kiosk", "\u30ad\u30aa\u30b9\u30af\u30fb\u58f2\u5e97", "Kiosk");
        putLabel(m, "shop=general", "\u500b\u4eba\u5546\u5e97\u30fb\u3088\u308d\u305a\u5c4b", "General Store");
        putLabel(m, "shop=grocery", "\u98df\u6599\u54c1\u5e97", "Grocery Store");
        putLabel(m, "shop=greengrocer", "\u9752\u679c\u5e97\u30fb\u516b\u767e\u5c4b", "Greengrocer");
        putLabel(m, "shop=bakery", "\u30d1\u30f3\u5c4b", "Bakery");
        putLabel(m, "shop=butcher", "\u7cbe\u8089\u5e97", "Butcher");
        putLabel(m, "shop=seafood", "\u9bae\u9b5a\u5e97", "Seafood Shop");
        putLabel(m, "shop=deli", "\u60e3\u83dc\u5e97", "Deli");
        putLabel(m, "shop=department_store", "\u767e\u8ca8\u5e97", "Department Store");
        putLabel(m, "shop=variety_store", "\u65e5\u7528\u96d1\u8ca8\u5e97", "Variety Store");
        putLabel(m, "shop=chemist", "\u30c9\u30e9\u30c3\u30b0\u30b9\u30c8\u30a2", "Drugstore");
        putLabel(m, "shop=farm", "\u76f4\u58f2\u6240", "Farm Shop");
        putLabel(m, "shop=food", "\u98df\u6599\u54c1\u5e97", "Food Shop");
        putLabel(m, "shop=beverages", "\u98f2\u6599\u5e97", "Beverage Shop");
        putLabel(m, "shop=dairy", "\u4e73\u88fd\u54c1\u5e97", "Dairy Shop");
        putLabel(m, "shop=mini_mart", "\u30df\u30cb\u30de\u30fc\u30c8", "Mini Mart");
        putLabel(m, "shop=minimarket", "\u30df\u30cb\u30de\u30fc\u30c8", "Mini Market");
        putLabel(m, "shop=rice", "\u7c73\u7a40\u5e97", "Rice Shop");
        putLabel(m, "shop=tea", "\u8336\u8217", "Tea Shop");
        putLabel(m, "shop=confectionery", "\u83d3\u5b50\u5e97", "Confectionery");
        putLabel(m, "shop=alcohol", "\u9152\u5e97", "Liquor Store");
        putLabel(m, "shop=health_food", "\u5065\u5eb7\u98df\u54c1\u5e97", "Health Food");
        putLabel(m, "shop=frozen_food", "\u51b7\u51cd\u98df\u54c1\u5e97", "Frozen Food");
        putLabel(m, "shop=doityourself", "\u30db\u30fc\u30e0\u30bb\u30f3\u30bf\u30fc", "Hardware / DIY");
        putLabel(m, "shop=hardware", "\u91d1\u7269\u30fb\u65e5\u7528\u54c1", "Hardware Store");
        putLabel(m, "shop=mall", "\u30b7\u30e7\u30c3\u30d4\u30f3\u30b0\u30e2\u30fc\u30eb", "Shopping Mall");
        putLabel(m, "shop=wholesale", "\u696d\u52d9\u30b9\u30fc\u30d1\u30fc", "Wholesale Store");
        putLabel(m, "amenity=marketplace", "\u5e02\u5834\u30fb\u671d\u5e02", "Marketplace");
        putLabel(m, "amenity=michinoeki", "\u9053\u306e\u99c5", "Roadside Station");
        putLabel(m, "services=michinoeki", "\u9053\u306e\u99c5", "Roadside Station");
        putLabel(m, "highway=services", "\u30b5\u30fc\u30d3\u30b9\u30a8\u30ea\u30a2\u30fb\u9053\u306e\u99c5", "Service Area");
        putLabel(m, "highway=rest_area", "\u4f11\u61a9\u6240\u30fbPA", "Rest Area");
        // Eating and drinking
        putLabel(m, "amenity=restaurant", "\u98f2\u98df\u5e97", "Restaurant");
        putLabel(m, "amenity=fast_food", "\u30d5\u30a1\u30b9\u30c8\u30d5\u30fc\u30c9", "Fast Food");
        putLabel(m, "amenity=cafe", "\u30ab\u30d5\u30a7", "Cafe");
        putLabel(m, "amenity=pub", "\u30d1\u30d6\uff0f\u5c45\u9152\u5c4b", "Pub");
        putLabel(m, "amenity=bar", "\u30d0\u30fc", "Bar");
        putLabel(m, "amenity=food_court", "\u30d5\u30fc\u30c9\u30b3\u30fc\u30c8", "Food Court");
        putLabel(m, "amenity=ice_cream", "\u30a2\u30a4\u30b9\u30af\u30ea\u30fc\u30e0\u5e97", "Ice Cream");
        // Toilets
        putLabel(m, "amenity=toilets", "\u516c\u8846\u30c8\u30a4\u30ec", "Public Toilet");
        // Emergency (Shelter, Water, Medical)
        putLabel(m, "emergency=assembly_point", "\u907f\u96e3\u5834\u6240", "Evacuation Shelter");
        putLabel(m, "emergency=shelter", "\u907f\u96e3\u6240", "Evacuation Shelter");
        putLabel(m, "emergency=designated", "\u6307\u5b9a\u907f\u96e3\u6240", "Designated Shelter");
        putLabel(m, "social_facility=shelter", "\u907f\u96e3\u5834\u6240", "Shelter");
        putLabel(m, "amenity=shelter", "\u907f\u96e3\u5c0f\u5c4b\u30fb\u6771\u5c4b", "Shelter");
        putLabel(m, "amenity=drinking_water", "\u6c34\u98f2\u307f\u5834", "Drinking Water");
        putLabel(m, "man_made=water_well", "\u4e95\u6238\u30fb\u6c34\u6e90", "Water Well");
        putLabel(m, "man_made=water_tap", "\u7d66\u6c34\u6813", "Water Tap");
        putLabel(m, "emergency=water_tank", "\u8caf\u6c34\u69fd", "Water Tank");
        putLabel(m, "amenity=hospital", "\u75c5\u9662", "Hospital");
        putLabel(m, "amenity=clinic", "\u8a3a\u7642\u6240\u30fb\u30af\u30ea\u30cb\u30c3\u30af", "Clinic");
        putLabel(m, "amenity=doctors", "\u533b\u9662", "Doctors");
        putLabel(m, "amenity=pharmacy", "\u85ac\u5c40", "Pharmacy");
        putLabel(m, "amenity=police", "\u8b66\u5bdf\u7f72\u30fb\u4ea4\u756a", "Police");
        putLabel(m, "amenity=fire_station", "\u6d88\u9632\u7f72", "Fire Station");
        putLabel(m, "amenity=community_centre", "\u516c\u6c11\u9928\u30fb\u5730\u533a\u30bb\u30f3\u30bf\u30fc", "Community Centre");
        putLabel(m, "amenity=townhall", "\u5f79\u5834\u30fb\u5e02\u533a\u753a\u6751", "Town Hall");
        putLabel(m, "amenity=school", "\u5b66\u6821", "School");
        putLabel(m, "leisure=park", "\u516c\u5712", "Park");
        putLabel(m, "amenity=bicycle_parking", "\u99d0\u8f2a\u5834", "Bicycle Parking");
        // Kinds that only name places which have a name of their own.
        putNamedOnly(m, "highway=traffic_signals", "\u4fe1\u53f7\u30fb\u4ea4\u5dee\u70b9", "Intersection");
        putNamedOnly(m, "highway=motorway_junction", "\u9ad8\u901f\u306e\u51fa\u5165\u53e3", "Motorway Junction");
        putNamedOnly(m, "tourism=information", "\u6848\u5185\u6240\u30fb\u6848\u5185\u56f3", "Information");
        putNamedOnly(m, "tourism=hotel", "\u30db\u30c6\u30eb", "Hotel");
        putNamedOnly(m, "tourism=attraction", "\u89b3\u5149\u540d\u6240", "Attraction");
        putNamedOnly(m, "tourism=museum", "\u535a\u7269\u9928\u30fb\u7f8e\u8853\u9928", "Museum");
        putNamedOnly(m, "amenity=place_of_worship", "\u5bfa\u793e\u30fb\u6559\u4f1a", "Place of Worship");
        putNamedOnly(m, "amenity=bank", "\u9280\u884c", "Bank");
        putNamedOnly(m, "amenity=post_office", "\u90f5\u4fbf\u5c40", "Post Office");
        putNamedOnly(m, "amenity=library", "\u56f3\u66f8\u9928", "Library");
        putNamedOnly(m, "amenity=university", "\u5927\u5b66", "University");
        putNamedOnly(m, "amenity=parking", "\u99d0\u8eca\u5834", "Parking");
        putNamedOnly(m, "amenity=bicycle_rental", "\u30b7\u30a7\u30a2\u30b5\u30a4\u30af\u30eb", "Bicycle Rental");
        putNamedOnly(m, "amenity=fuel", "\u30ac\u30bd\u30ea\u30f3\u30b9\u30bf\u30f3\u30c9", "Gas Station");
        putNamedOnly(m, "amenity=kindergarten", "\u5e7c\u7a1a\u5712", "Kindergarten");
        return m;
    }

    private static void putNamedOnly(Map<String, String[]> m, String kv, String ja, String en) {
        m.put(kv, new String[] { ja, en, "named" });
    }

    /**
     * The {@code key=value} tags whose Japanese or English label contains the normalized word, as
     * key to values.
     */
    static Map<String, Set<String>> labelledTags(String word) {
        Map<String, Set<String>> found = new HashMap<String, Set<String>>();
        for (Map.Entry<String, String[]> label : TAG_LABELS.entrySet()) {
            if (SearchScorer.normalize(label.getValue()[0]).contains(word)
                    || SearchScorer.normalize(label.getValue()[1]).contains(word)) {
                int eq = label.getKey().indexOf('=');
                String key = label.getKey().substring(0, eq);
                Set<String> values = found.get(key);
                if (values == null) {
                    values = new HashSet<String>();
                    found.put(key, values);
                }
                values.add(label.getKey().substring(eq + 1));
            }
        }
        return found;
    }

    private static void putLabel(Map<String, String[]> m, String kv, String ja, String en) {
        m.put(kv, new String[] { ja, en });
    }

    /**
     * Parses Mapsforge POI SQLite {@code data} blob ({@code key=value} lines separated by CR/LF).
     */
    public static Map<String, String> parseRawTagLines(String rawData) {
        Map<String, String> tags = new LinkedHashMap<String, String>();
        if (rawData == null || rawData.isEmpty()) {
            return tags;
        }
        String[] lines = rawData.split("[\\r\\n]+");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).trim();
            String val = line.substring(eq + 1).trim();
            if (!key.isEmpty() && !val.isEmpty() && !tags.containsKey(key)) {
                tags.put(key, val);
            }
        }
        return tags;
    }

    /**
     * Evaluates whether a tag map matches one of the Spotlight categories using the global profile.
     */
    public static boolean matchesCategory(Map<String, String> tags, String categoryKey) {
        return SpotlightProfile.matchesCategory(tags, categoryKey, SpotlightProfile.PROFILE_GLOBAL);
    }

    /**
     * Evaluates whether a tag map matches one of the Spotlight categories under a regional profile.
     */
    public static boolean matchesCategory(Map<String, String> tags, String categoryKey, String profile) {
        return SpotlightProfile.matchesCategory(tags, categoryKey, profile);
    }

    /**
     * Summarizes POI/Way tags into localized name, OSM utility badges, category label, and bias.
     */
    public static PoiSummary formatSummary(
            Map<String, String> tags,
            String categoryKey,
            String fallbackCategoryTitle,
            boolean preferJapanese) {
        if (tags == null) {
            tags = new LinkedHashMap<String, String>();
        }
        String explicitName = extractPreferredName(tags, preferJapanese);
        String badges = extractUtilityBadges(tags, preferJapanese);
        String amenity = val(tags, "amenity");
        String railway = val(tags, "railway");
        String highway = val(tags, "highway");
        String shop = val(tags, "shop");
        String leisure = val(tags, "leisure");
        String emergency = val(tags, "emergency");
        String social = val(tags, "social_facility");

        boolean synthesized = false;
        String finalName = explicitName;
        // A nameless restaurant or cafe says nothing on a list, so it is left out.
        if (finalName.isEmpty() && !SpotlightProfile.isEatery(tags)) {
            String rescued = synthesizeFallbackName(tags, categoryKey, fallbackCategoryTitle, preferJapanese);
            if (!rescued.isEmpty()) {
                synthesized = true;
                StringBuilder sb = new StringBuilder(rescued);
                if ("toilets".equals(amenity)) {
                    String wheelchair = firstVal(tags, "toilets:wheelchair", "wheelchair");
                    if ("yes".equals(wheelchair) || "designated".equals(wheelchair)) {
                        sb.append(" [").append("\u267f").append(']');
                    }
                    if ("24/7".equals(val(tags, "opening_hours"))) {
                        sb.append(" [24h]");
                    }
                }
                finalName = sb.toString();
            }
        }

        String locCategory = localizeTagCategory(tags, fallbackCategoryTitle, preferJapanese);
        int bias = computePriorityBias(tags, categoryKey, explicitName);

        // For unnamed generic parks without emergency tag during emergency queries, return empty displayName
        // so tiny unnamed grass patches do not drown shelters, hospitals, clinics, and water sources.
        if (SpotlightProfile.CAT_EMERGENCY.equals(categoryKey) && explicitName.isEmpty()) {
            boolean isParkOnly = "park".equals(leisure)
                    || (amenity.isEmpty() && emergency.isEmpty() && social.isEmpty()
                    && val(tags, "man_made").isEmpty()
                    && fallbackCategoryTitle != null
                    && fallbackCategoryTitle.toLowerCase(Locale.US).contains("park"));
            if (isParkOnly && emergency.isEmpty() && social.isEmpty() && !"drinking_water".equals(amenity)) {
                finalName = "";
            }
        }

        // For unnamed generic highway=services/rest_area without michinoeki/name during food queries, skip
        // bare road-area polygons so actual shops, markets, and michinoeki stay prioritized.
        if ((SpotlightProfile.CAT_FOOD_SUPPLIES.equals(categoryKey) || "convenience".equals(categoryKey))
                && explicitName.isEmpty()
                && ("services".equals(highway) || "rest_area".equals(highway))
                && !"michinoeki".equals(val(tags, "services"))
                && !"michinoeki".equals(amenity)
                && shop.isEmpty()) {
            finalName = "";
        }

        String original = val(tags, ORIGINAL_NAME);
        if (original.isEmpty()) {
            original = val(tags, "name");
        }
        if (synthesized || finalName.isEmpty() || original.equals(finalName)) {
            original = "";
        }
        return new PoiSummary(finalName, badges, locCategory, bias, synthesized, original);
    }

    public static String extractPreferredName(Map<String, String> tags, boolean preferJapanese) {
        if (tags == null || tags.isEmpty()) {
            return "";
        }
        String nameDefault = val(tags, "name");
        String nameJa = val(tags, "name:ja");
        String nameEn = val(tags, "name:en");
        String intName = val(tags, "int_name");
        String altName = val(tags, "alt_name");
        String brand = val(tags, "brand");
        String ref = val(tags, "ref");

        if (preferJapanese) {
            if (!nameJa.isEmpty()) return nameJa;
            if (!nameDefault.isEmpty()) return nameDefault;
            if (!nameEn.isEmpty()) return nameEn;
            if (!intName.isEmpty()) return intName;
        } else {
            String language = Locale.getDefault().getLanguage();
            if (!"ja".equals(language) && !language.isEmpty()) {
                String own = val(tags, "name:" + language);
                if (!own.isEmpty()) return own;
                if (!nameDefault.isEmpty() && !nameEn.isEmpty()) {
                    // The same choice as for map names.
                    return PlainNameMapFile.localizedName(
                            nameDefault + "\ren\b" + nameEn, language);
                }
            }
            if (!nameDefault.isEmpty()) return nameDefault;
            if (!nameEn.isEmpty()) return nameEn;
            if (!intName.isEmpty()) return intName;
            if (!nameJa.isEmpty()) return nameJa;
        }
        if (!altName.isEmpty()) return altName;
        if (!brand.isEmpty()) return brand;
        if (!ref.isEmpty() && (!val(tags, "highway").isEmpty() || !val(tags, "route").isEmpty())) {
            return ref;
        }
        return "";
    }

    private static final String[] LABEL_LOOKUP_KEYS = {
            "emergency", "social_facility", "amenity", "man_made",
            "services", "shop", "railway", "station", "highway",
            "public_transport", "aerialway", "aeroway", "leisure", "tourism"
    };

    /** With {@code nameless}, skips the kinds that do not stand in for a missing name. */
    private static String lookupTagLabel(Map<String, String> tags, boolean preferJapanese, boolean nameless) {
        if (tags == null || tags.isEmpty()) {
            return "";
        }
        // Special check for station=subway before generic railway=station
        if ("subway".equals(val(tags, "station"))) {
            String[] pair = TAG_LABELS.get("station=subway");
            if (pair != null) {
                return pair[preferJapanese ? 0 : 1];
            }
        }
        for (int i = 0; i < LABEL_LOOKUP_KEYS.length; i++) {
            String k = LABEL_LOOKUP_KEYS[i];
            String v = val(tags, k);
            if (!v.isEmpty()) {
                String[] pair = TAG_LABELS.get(k + "=" + v);
                if (pair != null && !(nameless && pair.length > 2)) {
                    return pair[preferJapanese ? 0 : 1];
                }
            }
        }
        return "";
    }

    public static String synthesizeFallbackName(Map<String, String> tags, String categoryKey, boolean preferJapanese) {
        return synthesizeFallbackName(tags, categoryKey, "", preferJapanese);
    }

    public static String synthesizeFallbackName(
            Map<String, String> tags,
            String categoryKey,
            String fallbackCategoryTitle,
            boolean preferJapanese) {
        String labeled = lookupTagLabel(tags, preferJapanese, true);
        if (!labeled.isEmpty()) {
            return labeled;
        }
        String fallbackLower = fallbackCategoryTitle != null
                ? fallbackCategoryTitle.toLowerCase(Locale.US)
                : "";

        if (fallbackLower.contains("toilet")) {
            return preferJapanese ? "\u516c\u8846\u30c8\u30a4\u30ec" : "Public Toilet";
        }
        if (fallbackLower.contains("drinking water")) {
            return preferJapanese ? "\u6c34\u98f2\u307f\u5834" : "Drinking Water";
        }
        if (fallbackLower.contains("shelter")) {
            return preferJapanese ? "\u907f\u96e3\u5834\u6240" : "Evacuation Shelter";
        }
        if (fallbackLower.contains("hospital")) {
            return preferJapanese ? "\u75c5\u9662" : "Hospital";
        }
        if (fallbackLower.contains("clinic")) {
            return preferJapanese ? "\u8a3a\u7642\u6240" : "Clinic";
        }
        if (fallbackLower.contains("pharmacy")) {
            return preferJapanese ? "\u85ac\u5c40" : "Pharmacy";
        }
        if (fallbackLower.contains("school")) {
            return preferJapanese ? "\u5b66\u6821" : "School";
        }
        if ("bus_stop".equals(categoryKey) || fallbackLower.contains("bus")) {
            return preferJapanese ? "\u30d0\u30b9\u505c" : "Bus Stop";
        }
        if (fallbackLower.contains("convenience")) {
            return preferJapanese ? "\u30b3\u30f3\u30d3\u30cb" : "Convenience Store";
        }
        if (fallbackLower.contains("supermarket")) {
            return preferJapanese ? "\u30b9\u30fc\u30d1\u30fc" : "Supermarket";
        }
        if (fallbackLower.contains("marketplace")) {
            return preferJapanese ? "\u5e02\u5834\u30fb\u671d\u5e02" : "Market";
        }
        if (fallbackLower.contains("bicycle")) {
            return preferJapanese ? "\u99d0\u8f2a\u5834" : "Bicycle Parking";
        }
        if (SpotlightProfile.CAT_STATION.equals(categoryKey)) {
            return preferJapanese ? "\u99c5\u30fb\u4e57\u308a\u5834" : "Transit Stop";
        }
        return "";
    }

    public static String extractUtilityBadges(Map<String, String> tags, boolean preferJapanese) {
        if (tags == null || tags.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();

        String hours = val(tags, "opening_hours");
        if (!hours.isEmpty()) {
            if ("24/7".equals(hours)) {
                appendBadge(sb, "[24h]");
            } else {
                String compact = hours.length() > 24 ? hours.substring(0, 21) + "..." : hours;
                appendBadge(sb, "[" + compact + "]");
            }
        }

        String wheelchair = firstVal(tags, "toilets:wheelchair", "wheelchair");
        if ("yes".equals(wheelchair) || "designated".equals(wheelchair)) {
            appendBadge(sb, "[\u267f]");
        } else if ("limited".equals(wheelchair)) {
            appendBadge(sb, "[\u267f\u25b3]");
        }

        String water = val(tags, "drinking_water");
        if ("yes".equals(water) && !"drinking_water".equals(val(tags, "amenity"))) {
            appendBadge(sb, preferJapanese ? "[\u98f2\u6c34]" : "[Water]");
        }

        String bicycleParking = val(tags, "bicycle_parking");
        String capacity = val(tags, "capacity");
        if ("bicycle_parking".equals(val(tags, "amenity")) || !bicycleParking.isEmpty()) {
            if (!capacity.isEmpty()) {
                appendBadge(sb, preferJapanese ? "[\ud83d\udeb2 " + capacity + "\u53f0]" : "[\ud83d\udeb2 " + capacity + "]");
            } else {
                appendBadge(sb, "[\ud83d\udeb2]");
            }
        } else if (!capacity.isEmpty() && !"yes".equals(capacity)) {
            appendBadge(sb, preferJapanese ? "[\u53ce\u5bb9 " + capacity + "]" : "[Cap " + capacity + "]");
        }

        String ele = val(tags, "ele");
        if (!ele.isEmpty()) {
            try {
                double eleVal = Double.parseDouble(ele);
                if (!Double.isNaN(eleVal) && !Double.isInfinite(eleVal)) {
                    appendBadge(sb, "[" + GeoMath.formatElevation(eleVal) + "]");
                }
            } catch (NumberFormatException ignored) {
            }
        }

        String fee = val(tags, "fee");
        if ("yes".equals(fee)) {
            appendBadge(sb, preferJapanese ? "[\u6709\u6599]" : "[Fee]");
        } else if ("no".equals(fee)) {
            appendBadge(sb, preferJapanese ? "[\u7121\u6599]" : "[Free]");
        }

        String access = val(tags, "access");
        if ("customers".equals(access)) {
            appendBadge(sb, preferJapanese ? "[\u5ba2\u7528]" : "[Customers]");
        }

        return sb.toString();
    }

    public static String localizeTagCategory(
            Map<String, String> tags,
            String fallbackTitle,
            boolean preferJapanese) {
        String labeled = lookupTagLabel(tags, preferJapanese, false);
        if (!labeled.isEmpty()) {
            return labeled;
        }
        String amenity = val(tags, "amenity");
        String shop = val(tags, "shop");
        String highway = val(tags, "highway");
        if (!amenity.isEmpty()) {
            return amenity;
        }
        if (!shop.isEmpty()) {
            return shop;
        }
        if (!highway.isEmpty()) {
            return preferJapanese ? "\u9053\u8def" : "Road";
        }
        return fallbackTitle != null ? fallbackTitle : "";
    }

    private static int computePriorityBias(Map<String, String> tags, String categoryKey, String explicitName) {
        if (SpotlightProfile.CAT_EMERGENCY.equals(categoryKey)) {
            String emergency = val(tags, "emergency");
            String social = val(tags, "social_facility");
            String amenity = val(tags, "amenity");
            if ("assembly_point".equals(emergency) || "designated".equals(emergency)
                    || "shelter".equals(social) || "shelter".equals(amenity)
                    || "hospital".equals(amenity) || "drinking_water".equals(amenity)) {
                return 2;
            }
            if ("clinic".equals(amenity) || "pharmacy".equals(amenity)
                    || "community_centre".equals(amenity) || "school".equals(amenity)
                    || "water_well".equals(val(tags, "man_made")) || "water_tap".equals(val(tags, "man_made"))) {
                return 1;
            }
        }
        if (SpotlightProfile.CAT_FOOD_SUPPLIES.equals(categoryKey) || "convenience".equals(categoryKey)) {
            String shop = val(tags, "shop");
            if ("supermarket".equals(shop) || "convenience".equals(shop)
                    || "general".equals(shop) || "kiosk".equals(shop)
                    || "marketplace".equals(val(tags, "amenity"))
                    || "michinoeki".equals(val(tags, "services"))
                    || "michinoeki".equals(val(tags, "amenity"))) {
                return 2;
            }
            if ("farm".equals(shop) || "greengrocer".equals(shop) || "bakery".equals(shop)
                    || "food".equals(shop) || "department_store".equals(shop)) {
                return 1;
            }
        }
        if (SpotlightProfile.CAT_STATION.equals(categoryKey)
                || SpotlightProfile.CAT_BUS_STOP.equals(categoryKey)) {
            String railway = val(tags, "railway");
            if ("station".equals(railway) || "bus_station".equals(val(tags, "amenity"))) {
                return 2;
            }
            if ("halt".equals(railway) || "tram_stop".equals(railway) || "bus_stop".equals(val(tags, "highway"))) {
                return 1;
            }
        }
        return explicitName.isEmpty() ? 0 : 0;
    }

    private static void appendBadge(StringBuilder sb, String token) {
        if (sb.length() > 0) {
            sb.append(' ');
        }
        sb.append(token);
    }

    private static String val(Map<String, String> tags, String key) {
        String v = tags.get(key);
        return v != null ? v.trim() : "";
    }

    private static String firstVal(Map<String, String> tags, String k1, String k2) {
        String v1 = val(tags, k1);
        if (!v1.isEmpty()) {
            return v1;
        }
        return val(tags, k2);
    }
}
