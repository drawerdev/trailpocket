// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Java Open Location Code (Plus Code) and coordinate parser.
 * Zero external dependencies and zero Android SDK imports.
 */
public final class PlusCodeCodec {

    public static final String CODE_ALPHABET = "23456789CFGHJMPQRVWX";
    public static final char SEPARATOR = '+';
    public static final char PADDING_CHARACTER = '0';
    public static final int SEPARATOR_POSITION = 8;
    public static final int PAIR_CODE_LENGTH = 10;
    public static final int DEFAULT_CODE_LENGTH = 10;
    public static final int MAX_DIGIT_COUNT = 15;

    private static final double LATITUDE_MAX = 90.0;
    private static final double LONGITUDE_MAX = 180.0;
    private static final int ENCODING_BASE = CODE_ALPHABET.length(); // 20
    private static final int GRID_CODE_LENGTH = MAX_DIGIT_COUNT - PAIR_CODE_LENGTH; // 5
    private static final int GRID_COLUMNS = 4;
    private static final int GRID_ROWS = 5;
    private static final double[] PAIR_RESOLUTIONS = {20.0, 1.0, 0.05, 0.0025, 0.000125};

    private static final Pattern DECIMAL_PAIR_PATTERN = Pattern.compile(
            "^\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*[,\\s]\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*$"
    );

    private static final Pattern DMS_TOKEN_PATTERN = Pattern.compile(
            "([NSEWnsew])?\\s*(\\d{1,3})\\s*[°d\\s]\\s*(\\d{1,2})\\s*['m′\\s]\\s*(\\d{1,2}(?:\\.\\d+)?)\\s*(?:[\"s″])?\\s*([NSEWnsew])?"
    );

    public static final class CodeArea {
        public final double southLat;
        public final double westLon;
        public final double northLat;
        public final double eastLon;
        public final int codeLength;

        public CodeArea(double southLat, double westLon, double northLat, double eastLon, int codeLength) {
            this.southLat = southLat;
            this.westLon = westLon;
            this.northLat = northLat;
            this.eastLon = eastLon;
            this.codeLength = codeLength;
        }

        public double getCenterLat() {
            return Math.min(southLat + (northLat - southLat) / 2.0, LATITUDE_MAX);
        }

        public double getCenterLon() {
            return Math.min(westLon + (eastLon - westLon) / 2.0, LONGITUDE_MAX);
        }
    }

    public static final class ParsedCoordinate {
        public final double lat;
        public final double lon;
        public final String displayLabel;
        public final boolean plusCode;
        public final boolean shortPlusCode;

        public ParsedCoordinate(double lat, double lon, String displayLabel, boolean plusCode, boolean shortPlusCode) {
            this.lat = lat;
            this.lon = lon;
            this.displayLabel = displayLabel;
            this.plusCode = plusCode;
            this.shortPlusCode = shortPlusCode;
        }
    }

    private PlusCodeCodec() {
    }

    public static String encode(double latitude, double longitude) {
        return encode(latitude, longitude, DEFAULT_CODE_LENGTH);
    }

    public static String encode(double latitude, double longitude, int codeLength) {
        if (codeLength < 2 || (codeLength < PAIR_CODE_LENGTH && codeLength % 2 == 1)) {
            throw new IllegalArgumentException("Invalid code length: " + codeLength);
        }
        int clampedLength = Math.min(MAX_DIGIT_COUNT, codeLength);

        double lat = clipLatitude(latitude);
        double lon = normalizeLongitude(longitude);
        if (lat == LATITUDE_MAX) {
            lat = lat - computeLatitudePrecision(clampedLength);
        }

        StringBuilder code = new StringBuilder();
        double adjustedLat = lat + LATITUDE_MAX;
        double adjustedLon = lon + LONGITUDE_MAX;

        // Avoid floating point drift by working in integer grid units at pair/grid precision.
        double latRes = 400.0;
        double lonRes = 400.0;
        int digitCount = 0;

        while (digitCount < clampedLength && digitCount < PAIR_CODE_LENGTH) {
            latRes /= ENCODING_BASE;
            lonRes /= ENCODING_BASE;
            int latDigit = (int) Math.floor(adjustedLat / latRes);
            int lonDigit = (int) Math.floor(adjustedLon / lonRes);
            if (latDigit < 0) {
                latDigit = 0;
            } else if (latDigit >= ENCODING_BASE) {
                latDigit = ENCODING_BASE - 1;
            }
            if (lonDigit < 0) {
                lonDigit = 0;
            } else if (lonDigit >= ENCODING_BASE) {
                lonDigit = ENCODING_BASE - 1;
            }
            adjustedLat -= latDigit * latRes;
            adjustedLon -= lonDigit * lonRes;
            code.append(CODE_ALPHABET.charAt(latDigit));
            code.append(CODE_ALPHABET.charAt(lonDigit));
            digitCount += 2;
            if (digitCount == SEPARATOR_POSITION && digitCount < clampedLength) {
                code.append(SEPARATOR);
            }
        }

        if (code.length() < SEPARATOR_POSITION) {
            while (code.length() < SEPARATOR_POSITION) {
                code.append(PADDING_CHARACTER);
            }
            code.append(SEPARATOR);
        } else if (clampedLength == SEPARATOR_POSITION) {
            code.append(SEPARATOR);
        }

        if (clampedLength > PAIR_CODE_LENGTH) {
            for (int i = 0; i < GRID_CODE_LENGTH && digitCount < clampedLength; i++) {
                latRes /= GRID_ROWS;
                lonRes /= GRID_COLUMNS;
                int row = (int) Math.floor(adjustedLat / latRes);
                int col = (int) Math.floor(adjustedLon / lonRes);
                row = Math.max(0, Math.min(GRID_ROWS - 1, row));
                col = Math.max(0, Math.min(GRID_COLUMNS - 1, col));
                adjustedLat -= row * latRes;
                adjustedLon -= col * lonRes;
                code.append(CODE_ALPHABET.charAt(row * GRID_COLUMNS + col));
                digitCount++;
            }
        }

        return code.toString();
    }

    public static boolean isValid(String code) {
        if (code == null || code.isEmpty()) {
            return false;
        }
        String upper = code.trim().toUpperCase(Locale.US);
        int sepIdx = upper.indexOf(SEPARATOR);
        if (sepIdx == -1 || sepIdx != upper.lastIndexOf(SEPARATOR)) {
            return false;
        }
        if (sepIdx > SEPARATOR_POSITION || sepIdx % 2 == 1) {
            return false;
        }
        if (upper.length() == 1) {
            return false;
        }
        // Padding characters ('0') can only appear before '+' in suffix of first 8 chars.
        if (upper.indexOf(PADDING_CHARACTER) != -1) {
            if (sepIdx < SEPARATOR_POSITION) {
                return false;
            }
            if (upper.length() > SEPARATOR_POSITION + 1) {
                return false;
            }
            int firstPad = upper.indexOf(PADDING_CHARACTER);
            if (firstPad == 0 || firstPad % 2 == 1) {
                return false;
            }
            for (int i = firstPad; i < sepIdx; i++) {
                if (upper.charAt(i) != PADDING_CHARACTER) {
                    return false;
                }
            }
        }
        // If there are chars after separator, there must be at least 2.
        int afterSep = upper.length() - sepIdx - 1;
        if (afterSep == 1) {
            return false;
        }
        String stripped = upper.replace(String.valueOf(SEPARATOR), "").replace(String.valueOf(PADDING_CHARACTER), "");
        if (stripped.length() > MAX_DIGIT_COUNT || stripped.length() < 2) {
            return false;
        }
        for (int i = 0; i < stripped.length(); i++) {
            if (CODE_ALPHABET.indexOf(stripped.charAt(i)) == -1) {
                return false;
            }
        }
        return isValidFirstPairBounds(upper, sepIdx);
    }

    private static boolean isValidFirstPairBounds(String upper, int sepIdx) {
        if (sepIdx != SEPARATOR_POSITION) {
            return true;
        }
        int latIdx = CODE_ALPHABET.indexOf(upper.charAt(0));
        int lonIdx = CODE_ALPHABET.indexOf(upper.charAt(1));
        if (latIdx == -1 || lonIdx == -1) {
            return false;
        }
        // Lat goes up to 180 deg = 9 * 20; index > 8 means > 180. Lon goes up to 360 = 18 * 20; index > 17 invalid.
        if (latIdx * 20 >= 180) {
            return false;
        }
        if (lonIdx * 20 >= 360) {
            return false;
        }
        return true;
    }

    public static boolean isShort(String code) {
        if (!isValid(code)) {
            return false;
        }
        int sepIdx = code.trim().indexOf(SEPARATOR);
        return sepIdx >= 0 && sepIdx < SEPARATOR_POSITION;
    }

    public static boolean isFull(String code) {
        if (!isValid(code)) {
            return false;
        }
        int sepIdx = code.trim().indexOf(SEPARATOR);
        return sepIdx == SEPARATOR_POSITION;
    }

    public static CodeArea decode(String code) {
        if (!isFull(code)) {
            throw new IllegalArgumentException("Code must be a valid full Open Location Code: " + code);
        }
        String clean = code.trim().toUpperCase(Locale.US)
                .replace(String.valueOf(SEPARATOR), "")
                .replace(String.valueOf(PADDING_CHARACTER), "");
        if (clean.length() > MAX_DIGIT_COUNT) {
            clean = clean.substring(0, MAX_DIGIT_COUNT);
        }

        double southLat = -LATITUDE_MAX;
        double westLon = -LONGITUDE_MAX;
        double latRes = 400.0;
        double lonRes = 400.0;

        int pairDigits = Math.min(clean.length(), PAIR_CODE_LENGTH);
        for (int i = 0; i < pairDigits; i += 2) {
            latRes /= ENCODING_BASE;
            lonRes /= ENCODING_BASE;
            int latVal = CODE_ALPHABET.indexOf(clean.charAt(i));
            int lonVal = CODE_ALPHABET.indexOf(clean.charAt(i + 1));
            southLat += latVal * latRes;
            westLon += lonVal * lonRes;
        }

        for (int i = PAIR_CODE_LENGTH; i < clean.length(); i++) {
            latRes /= GRID_ROWS;
            lonRes /= GRID_COLUMNS;
            int val = CODE_ALPHABET.indexOf(clean.charAt(i));
            int row = val / GRID_COLUMNS;
            int col = val % GRID_COLUMNS;
            southLat += row * latRes;
            westLon += col * lonRes;
        }

        return new CodeArea(southLat, westLon, southLat + latRes, westLon + lonRes, clean.length());
    }

    public static String recoverNearest(String shortCode, double referenceLatitude, double referenceLongitude) {
        if (isFull(shortCode)) {
            return shortCode.trim().toUpperCase(Locale.US);
        }
        if (!isShort(shortCode)) {
            throw new IllegalArgumentException("Invalid short Plus Code: " + shortCode);
        }
        double refLat = clipLatitude(referenceLatitude);
        double refLon = normalizeLongitude(referenceLongitude);
        String cleanShort = shortCode.trim().toUpperCase(Locale.US);

        int paddingLength = SEPARATOR_POSITION - cleanShort.indexOf(SEPARATOR);
        double resolution = Math.pow(ENCODING_BASE, 2 - (paddingLength / 2.0));
        double halfResolution = resolution / 2.0;

        String refCode = encode(refLat, refLon, PAIR_CODE_LENGTH);
        String candidateFull = refCode.substring(0, paddingLength) + cleanShort;
        CodeArea area = decode(candidateFull);

        double centerLat = area.getCenterLat();
        double centerLon = area.getCenterLon();

        if (refLat + halfResolution < centerLat && centerLat - resolution >= -LATITUDE_MAX) {
            centerLat -= resolution;
        } else if (refLat - halfResolution > centerLat && centerLat + resolution <= LATITUDE_MAX) {
            centerLat += resolution;
        }

        if (refLon + halfResolution < centerLon) {
            centerLon -= resolution;
        } else if (refLon - halfResolution > centerLon) {
            centerLon += resolution;
        }

        return encode(centerLat, centerLon, area.codeLength);
    }

    /**
     * Parses decimal coordinates ("lat, lon"), DMS coordinates, geo: URI, or a full/short Plus Code.
     * Short Plus Codes are recovered around (refLat, refLon) when hasRef is true.
     */
    public static ParsedCoordinate parseLocationQuery(String query, double refLat, double refLon, boolean hasRef) {
        if (query == null) {
            return null;
        }
        String trimmed = normalizeQuery(query).trim();
        if (trimmed.isEmpty()) {
            return null;
        }

        // 1. geo:lat,lon or geo:0,0?q=lat,lon(label)
        if (trimmed.toLowerCase(Locale.US).startsWith("geo:")) {
            ParsedCoordinate geo = parseGeoUri(trimmed);
            if (geo != null) {
                return geo;
            }
        }

        // 2. Full or short Plus Code (supports optional locality suffix like "MQJ8+FV Tokyo")
        int plusIdx = trimmed.indexOf(SEPARATOR);
        if (plusIdx > 0) {
            String firstToken = trimmed;
            int spaceIdx = -1;
            for (int i = 0; i < trimmed.length(); i++) {
                if (Character.isWhitespace(trimmed.charAt(i))) {
                    spaceIdx = i;
                    break;
                }
            }
            if (spaceIdx > 0) {
                firstToken = trimmed.substring(0, spaceIdx);
            }
            String upperToken = firstToken.toUpperCase(Locale.US);
            if (isFull(upperToken)) {
                CodeArea area = decode(upperToken);
                return new ParsedCoordinate(area.getCenterLat(), area.getCenterLon(), upperToken, true, false);
            }
            if (isShort(upperToken) && hasRef) {
                String recovered = recoverNearest(upperToken, refLat, refLon);
                CodeArea area = decode(recovered);
                return new ParsedCoordinate(area.getCenterLat(), area.getCenterLon(), recovered, true, true);
            }
        }

        // 3. Decimal degrees: "35.6812, 139.7671" or "35.6812 139.7671"
        Matcher decMatcher = DECIMAL_PAIR_PATTERN.matcher(trimmed);
        if (decMatcher.matches()) {
            try {
                double lat = Double.parseDouble(decMatcher.group(1));
                double lon = Double.parseDouble(decMatcher.group(2));
                if (isValidLatLon(lat, lon)) {
                    String label = String.format(Locale.US, "%.5f, %.5f", lat, lon);
                    return new ParsedCoordinate(lat, lon, label, false, false);
                }
            } catch (NumberFormatException ignored) {
            }
        }

        // 4. DMS: e.g. 35°40'52.3"N 139°46'01.5"E
        ParsedCoordinate dms = parseDmsPair(trimmed);
        if (dms != null) {
            return dms;
        }

        return null;
    }

    /**
     * Turns what a Japanese keyboard types into plain ASCII for the parsers: full-width digits,
     * period, comma, plus, minus, colon, letters and space (NFKC), the ideographic comma "、",
     * and the other dash and prime signs people paste.
     */
    static String normalizeQuery(String query) {
        // Map the signs first: NFKC would turn a double prime into two primes.
        StringBuilder out = new StringBuilder(query.length());
        for (int i = 0; i < query.length(); i++) {
            char c = query.charAt(i);
            switch (c) {
                case '、': // ideographic comma
                    out.append(',');
                    break;
                case '−': // minus sign
                case '‐': // hyphen
                case '‑': // non-breaking hyphen
                case '‒': // figure dash
                case '–': // en dash
                case '—': // em dash
                case 'ー': // katakana long vowel mark, often typed for minus
                    out.append('-');
                    break;
                case '′': // prime
                case '’': // right single quotation mark
                    out.append('\'');
                    break;
                case '″': // double prime
                case '”': // right double quotation mark
                    out.append('"');
                    break;
                default:
                    out.append(c);
                    break;
            }
        }
        // Full-width digits, letters, period, comma, plus, minus and space become ASCII.
        return Normalizer.normalize(out, Normalizer.Form.NFKC);
    }

    private static ParsedCoordinate parseGeoUri(String trimmed) {
        String body = trimmed.substring(4);
        int qIdx = body.indexOf('?');
        String coordPart = qIdx >= 0 ? body.substring(0, qIdx) : body;
        String queryPart = qIdx >= 0 ? body.substring(qIdx + 1) : "";

        if (queryPart.contains("q=")) {
            int qPos = queryPart.indexOf("q=") + 2;
            int ampPos = queryPart.indexOf('&', qPos);
            String qVal = ampPos >= 0 ? queryPart.substring(qPos, ampPos) : queryPart.substring(qPos);
            int parenIdx = qVal.indexOf('(');
            String label = null;
            if (parenIdx > 0 && qVal.endsWith(")")) {
                label = qVal.substring(parenIdx + 1, qVal.length() - 1);
                qVal = qVal.substring(0, parenIdx);
            }
            ParsedCoordinate qCoord = parseDecimalPairString(qVal);
            if (qCoord != null) {
                return new ParsedCoordinate(
                        qCoord.lat,
                        qCoord.lon,
                        label != null && !label.trim().isEmpty() ? label.trim() : qCoord.displayLabel,
                        false,
                        false
                );
            }
        }

        ParsedCoordinate mainCoord = parseDecimalPairString(coordPart);
        if (mainCoord != null && (Math.abs(mainCoord.lat) > 1e-6 || Math.abs(mainCoord.lon) > 1e-6)) {
            return mainCoord;
        }
        return null;
    }

    private static ParsedCoordinate parseDecimalPairString(String raw) {
        Matcher m = DECIMAL_PAIR_PATTERN.matcher(raw);
        if (!m.matches()) {
            return null;
        }
        try {
            double lat = Double.parseDouble(m.group(1));
            double lon = Double.parseDouble(m.group(2));
            if (isValidLatLon(lat, lon)) {
                return new ParsedCoordinate(lat, lon, String.format(Locale.US, "%.5f, %.5f", lat, lon), false, false);
            }
        } catch (NumberFormatException ignored) {
        }
        return null;
    }

    private static ParsedCoordinate parseDmsPair(String trimmed) {
        Matcher m = DMS_TOKEN_PATTERN.matcher(trimmed);
        double[] values = new double[2];
        char[] dirs = new char[2];
        int count = 0;
        while (m.find() && count < 2) {
            try {
                String prefixDir = m.group(1);
                double deg = Double.parseDouble(m.group(2));
                double min = Double.parseDouble(m.group(3));
                double sec = Double.parseDouble(m.group(4));
                String suffixDir = m.group(5);
                if (min >= 60.0 || sec >= 60.0) {
                    return null;
                }
                double dec = deg + min / 60.0 + sec / 3600.0;
                char dir = '\0';
                if (suffixDir != null && !suffixDir.isEmpty()) {
                    dir = Character.toUpperCase(suffixDir.charAt(0));
                } else if (prefixDir != null && !prefixDir.isEmpty()) {
                    dir = Character.toUpperCase(prefixDir.charAt(0));
                }
                if (dir == 'S' || dir == 'W') {
                    dec = -dec;
                }
                values[count] = dec;
                dirs[count] = dir;
                count++;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        if (count != 2) {
            return null;
        }
        double lat = values[0];
        double lon = values[1];
        if ((dirs[0] == 'E' || dirs[0] == 'W') && (dirs[1] == 'N' || dirs[1] == 'S')) {
            lat = values[1];
            lon = values[0];
        }
        if (!isValidLatLon(lat, lon)) {
            return null;
        }
        return new ParsedCoordinate(lat, lon, String.format(Locale.US, "%.5f, %.5f", lat, lon), false, false);
    }

    public static boolean isValidLatLon(double lat, double lon) {
        return !Double.isNaN(lat) && !Double.isNaN(lon)
                && !Double.isInfinite(lat) && !Double.isInfinite(lon)
                && lat >= -LATITUDE_MAX && lat <= LATITUDE_MAX
                && lon >= -LONGITUDE_MAX && lon <= LONGITUDE_MAX;
    }

    private static double clipLatitude(double latitude) {
        return Math.min(Math.max(latitude, -LATITUDE_MAX), LATITUDE_MAX);
    }

    private static double normalizeLongitude(double longitude) {
        double lon = longitude;
        while (lon < -LONGITUDE_MAX) {
            lon += 360.0;
        }
        while (lon >= LONGITUDE_MAX) {
            lon -= 360.0;
        }
        return lon;
    }

    private static double computeLatitudePrecision(int codeLength) {
        if (codeLength <= PAIR_CODE_LENGTH) {
            return Math.pow(ENCODING_BASE, Math.floor((codeLength / -2.0) + 2.0));
        }
        return Math.pow(ENCODING_BASE, -3.0) / Math.pow(GRID_ROWS, codeLength - PAIR_CODE_LENGTH);
    }
}
