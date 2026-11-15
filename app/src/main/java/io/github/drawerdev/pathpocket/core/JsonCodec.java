// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lightweight zero-dependency Pure Java JSON serializer and parser for bookmarks,
 * preferences, and search history.
 */
public final class JsonCodec {

    private static final int MAX_DEPTH = 128;

    private JsonCodec() {
    }

    /**
     * Parses a JSON value ({@link Map}, {@link List}, {@link String}, {@link Long}, {@link Double},
     * {@link Boolean}, or {@code null}).
     *
     * @param json JSON text
     * @return parsed Java object
     * @throws IllegalArgumentException if {@code json} is {@code null}, empty, or malformed
     */
    public static Object parse(String json) {
        if (json == null) {
            throw new IllegalArgumentException("JSON input must not be null");
        }
        Parser parser = new Parser(json);
        parser.skipWhitespace();
        if (parser.isAtEnd()) {
            throw new IllegalArgumentException("JSON input is empty");
        }
        Object value = parser.readValue(0);
        parser.skipWhitespace();
        if (!parser.isAtEnd()) {
            throw new IllegalArgumentException("Unexpected trailing character at index " + parser.pos);
        }
        return value;
    }

    /**
     * Parses a JSON object into a {@link Map}.
     *
     * @param json JSON object string
     * @return parsed map preserving key order
     * @throws IllegalArgumentException if {@code json} is malformed or not a JSON object
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String json) {
        Object parsed = parse(json);
        if (!(parsed instanceof Map)) {
            throw new IllegalArgumentException("Expected JSON object");
        }
        return (Map<String, Object>) parsed;
    }

    /**
     * Parses a JSON array into a {@link List}.
     *
     * @param json JSON array string
     * @return parsed list
     * @throws IllegalArgumentException if {@code json} is malformed or not a JSON array
     */
    @SuppressWarnings("unchecked")
    public static List<Object> parseArray(String json) {
        Object parsed = parse(json);
        if (!(parsed instanceof List)) {
            throw new IllegalArgumentException("Expected JSON array");
        }
        return (List<Object>) parsed;
    }

    /**
     * Serializes a Java value ({@code null}, {@link Boolean}, {@link Number}, {@link String},
     * {@link Map}, or {@link Collection}) into compact JSON.
     *
     * @param value value to serialize
     * @return JSON string
     */
    public static String stringify(Object value) {
        StringBuilder sb = new StringBuilder(128);
        writeValue(sb, value);
        return sb.toString();
    }

    /**
     * Encodes a list of {@link BookmarkItem} objects as a JSON array string.
     *
     * @param items bookmarks to serialize (may be {@code null} or empty)
     * @return JSON array string
     */
    public static String encodeBookmarks(List<BookmarkItem> items) {
        if (items == null || items.isEmpty()) {
            return "[]";
        }
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>(items.size());
        for (int i = 0; i < items.size(); i++) {
            BookmarkItem item = items.get(i);
            if (item == null) {
                continue;
            }
            Map<String, Object> obj = new LinkedHashMap<String, Object>();
            obj.put("id", item.getId());
            obj.put("name", item.getName());
            obj.put("note", item.getNote());
            obj.put("lat", Double.valueOf(item.getLat()));
            obj.put("lon", Double.valueOf(item.getLon()));
            obj.put("createdAtMs", Long.valueOf(item.getCreatedAtMs()));
            list.add(obj);
        }
        return stringify(list);
    }

    /**
     * Decodes a JSON array string into a list of {@link BookmarkItem} objects.
     *
     * @param json JSON array string; {@code null} or blank returns an empty list
     * @return immutable list of decoded bookmarks
     * @throws IllegalArgumentException if {@code json} is malformed or contains invalid bookmark entries
     */
    public static List<BookmarkItem> decodeBookmarks(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<Object> array = parseArray(json);
        List<BookmarkItem> result = new ArrayList<BookmarkItem>(array.size());
        for (int i = 0; i < array.size(); i++) {
            Object raw = array.get(i);
            if (!(raw instanceof Map)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) raw;
            try {
                String id = asString(map.get("id"));
                String name = asString(map.get("name"));
                String note = asString(map.get("note"));
                double lat = asDouble(map.get("lat"), "lat");
                double lon = asDouble(map.get("lon"), "lon");
                long createdAtMs = asLong(map.get("createdAtMs"), 0L);
                if (!BookmarkItem.isValidCoordinate(lat, lon)) {
                    continue;
                }
                result.add(new BookmarkItem(id, name, note, lat, lon, createdAtMs));
            } catch (IllegalArgumentException ignored) {
                // Skip malformed entry while rescuing valid bookmarks in the array.
            }
        }
        if (!array.isEmpty() && result.isEmpty()) {
            throw new IllegalArgumentException("No valid bookmark entries found");
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Encodes a string key-value map (e.g. preferences) into JSON.
     *
     * @param map string map
     * @return JSON object string
     */
    public static String encodeStringMap(Map<String, String> map) {
        if (map == null || map.isEmpty()) {
            return "{}";
        }
        return stringify(map);
    }

    /**
     * Decodes a JSON object string into a {@code Map<String, String>}.
     *
     * @param json JSON object string; {@code null} or blank returns an empty map
     * @return decoded map preserving key order
     * @throws IllegalArgumentException if {@code json} is malformed or not a JSON object
     */
    public static Map<String, String> decodeStringMap(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Object> obj = parseObject(json);
        Map<String, String> out = new LinkedHashMap<String, String>(obj.size());
        for (Map.Entry<String, Object> entry : obj.entrySet()) {
            Object val = entry.getValue();
            out.put(entry.getKey(), val == null ? "" : String.valueOf(val));
        }
        return out;
    }

    /**
     * Encodes a list of strings (e.g. search history) as a JSON array string.
     *
     * @param items string list
     * @return JSON array string
     */
    public static String encodeStringList(List<String> items) {
        if (items == null || items.isEmpty()) {
            return "[]";
        }
        return stringify(items);
    }

    /**
     * Decodes a JSON array string into a list of strings.
     *
     * @param json JSON array string; {@code null} or blank returns an empty list
     * @return list of strings
     * @throws IllegalArgumentException if {@code json} is malformed or not a JSON array
     */
    public static List<String> decodeStringList(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<Object> array = parseArray(json);
        List<String> out = new ArrayList<String>(array.size());
        for (int i = 0; i < array.size(); i++) {
            Object val = array.get(i);
            out.add(val == null ? "" : String.valueOf(val));
        }
        return out;
    }

    private static String asString(Object val) {
        return val == null ? "" : String.valueOf(val);
    }

    private static double asDouble(Object val, String field) {
        if (!(val instanceof Number)) {
            throw new IllegalArgumentException("Missing or non-numeric field: " + field);
        }
        double d = ((Number) val).doubleValue();
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            throw new IllegalArgumentException("Non-finite field: " + field);
        }
        return d;
    }

    private static long asLong(Object val, long defaultValue) {
        if (val == null) {
            return defaultValue;
        }
        if (!(val instanceof Number)) {
            throw new IllegalArgumentException("Non-numeric timestamp field");
        }
        return ((Number) val).longValue();
    }

    private static void writeValue(StringBuilder sb, Object value) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof Boolean) {
            sb.append(((Boolean) value).booleanValue() ? "true" : "false");
        } else if (value instanceof Number) {
            writeNumber(sb, (Number) value);
        } else if (value instanceof String) {
            writeString(sb, (String) value);
        } else if (value instanceof Map) {
            writeMap(sb, (Map<?, ?>) value);
        } else if (value instanceof Collection) {
            writeCollection(sb, (Collection<?>) value);
        } else {
            writeString(sb, String.valueOf(value));
        }
    }

    private static void writeNumber(StringBuilder sb, Number num) {
        if (num instanceof Double) {
            double d = num.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                sb.append("null");
                return;
            }
        } else if (num instanceof Float) {
            float f = num.floatValue();
            if (Float.isNaN(f) || Float.isInfinite(f)) {
                sb.append("null");
                return;
            }
        }
        sb.append(num.toString());
    }

    private static void writeMap(StringBuilder sb, Map<?, ?> map) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            writeString(sb, String.valueOf(entry.getKey()));
            sb.append(':');
            writeValue(sb, entry.getValue());
        }
        sb.append('}');
    }

    private static void writeCollection(StringBuilder sb, Collection<?> col) {
        sb.append('[');
        boolean first = true;
        for (Object item : col) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            writeValue(sb, item);
        }
        sb.append(']');
    }

    private static void writeString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append("\\u00");
                        String hex = Integer.toHexString(c).toUpperCase(java.util.Locale.ROOT);
                        if (hex.length() == 1) {
                            sb.append('0');
                        }
                        sb.append(hex);
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        sb.append('"');
    }

    private static final class Parser {
        private final String src;
        private final int len;
        int pos;

        Parser(String src) {
            this.src = src;
            this.len = src.length();
        }

        boolean isAtEnd() {
            return pos >= len;
        }

        void skipWhitespace() {
            while (pos < len) {
                char c = src.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        Object readValue(int depth) {
            if (depth > MAX_DEPTH) {
                throw new IllegalArgumentException("JSON nesting exceeds maximum depth");
            }
            skipWhitespace();
            if (pos >= len) {
                throw new IllegalArgumentException("Unexpected end of JSON input");
            }
            char c = src.charAt(pos);
            switch (c) {
                case '{':
                    return readObject(depth + 1);
                case '[':
                    return readArray(depth + 1);
                case '"':
                    return readString();
                case 't':
                    return readLiteral("true", Boolean.TRUE);
                case 'f':
                    return readLiteral("false", Boolean.FALSE);
                case 'n':
                    return readLiteral("null", null);
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return readNumber();
                    }
                    throw new IllegalArgumentException("Unexpected character '" + c + "' at index " + pos);
            }
        }

        private Map<String, Object> readObject(int depth) {
            pos++; // '{'
            skipWhitespace();
            Map<String, Object> map = new LinkedHashMap<String, Object>();
            if (pos < len && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (pos >= len || src.charAt(pos) != '"') {
                    throw new IllegalArgumentException("Expected string key at index " + pos);
                }
                String key = readString();
                skipWhitespace();
                if (pos >= len || src.charAt(pos) != ':') {
                    throw new IllegalArgumentException("Expected ':' after key at index " + pos);
                }
                pos++;
                Object val = readValue(depth);
                map.put(key, val);
                skipWhitespace();
                if (pos >= len) {
                    throw new IllegalArgumentException("Unterminated JSON object");
                }
                char next = src.charAt(pos++);
                if (next == '}') {
                    return map;
                }
                if (next != ',') {
                    throw new IllegalArgumentException("Expected ',' or '}' at index " + (pos - 1));
                }
            }
        }

        private List<Object> readArray(int depth) {
            pos++; // '['
            skipWhitespace();
            List<Object> list = new ArrayList<Object>();
            if (pos < len && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (true) {
                Object val = readValue(depth);
                list.add(val);
                skipWhitespace();
                if (pos >= len) {
                    throw new IllegalArgumentException("Unterminated JSON array");
                }
                char next = src.charAt(pos++);
                if (next == ']') {
                    return list;
                }
                if (next != ',') {
                    throw new IllegalArgumentException("Expected ',' or ']' at index " + (pos - 1));
                }
            }
        }

        private String readString() {
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (pos < len) {
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c < 0x20) {
                    throw new IllegalArgumentException("Unescaped control character in string at index " + (pos - 1));
                }
                if (c == '\\') {
                    if (pos >= len) {
                        throw new IllegalArgumentException("Unterminated escape sequence");
                    }
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"':
                            sb.append('"');
                            break;
                        case '\\':
                            sb.append('\\');
                            break;
                        case '/':
                            sb.append('/');
                            break;
                        case 'b':
                            sb.append('\b');
                            break;
                        case 'f':
                            sb.append('\f');
                            break;
                        case 'n':
                            sb.append('\n');
                            break;
                        case 'r':
                            sb.append('\r');
                            break;
                        case 't':
                            sb.append('\t');
                            break;
                        case 'u':
                            sb.append(readUnicodeEscape());
                            break;
                        default:
                            throw new IllegalArgumentException("Invalid escape '\\" + esc + "' at index " + (pos - 1));
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private char readUnicodeEscape() {
            if (pos + 4 > len) {
                throw new IllegalArgumentException("Incomplete unicode escape at index " + pos);
            }
            int code = 0;
            for (int i = 0; i < 4; i++) {
                char h = src.charAt(pos++);
                int digit;
                if (h >= '0' && h <= '9') {
                    digit = h - '0';
                } else if (h >= 'a' && h <= 'f') {
                    digit = 10 + (h - 'a');
                } else if (h >= 'A' && h <= 'F') {
                    digit = 10 + (h - 'A');
                } else {
                    throw new IllegalArgumentException("Invalid hex digit '" + h + "' in unicode escape");
                }
                code = (code << 4) | digit;
            }
            return (char) code;
        }

        private Object readLiteral(String literal, Object value) {
            if (pos + literal.length() > len || !src.regionMatches(pos, literal, 0, literal.length())) {
                throw new IllegalArgumentException("Invalid literal at index " + pos);
            }
            pos += literal.length();
            return value;
        }

        private Number readNumber() {
            int start = pos;
            if (src.charAt(pos) == '-') {
                pos++;
            }
            if (pos >= len) {
                throw new IllegalArgumentException("Invalid number at index " + start);
            }
            if (src.charAt(pos) == '0') {
                pos++;
                if (pos < len && src.charAt(pos) >= '0' && src.charAt(pos) <= '9') {
                    throw new IllegalArgumentException("Leading zero in number at index " + start);
                }
            } else if (src.charAt(pos) >= '1' && src.charAt(pos) <= '9') {
                while (pos < len && src.charAt(pos) >= '0' && src.charAt(pos) <= '9') {
                    pos++;
                }
            } else {
                throw new IllegalArgumentException("Invalid number at index " + start);
            }

            boolean isFloat = false;
            if (pos < len && src.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                if (pos >= len || src.charAt(pos) < '0' || src.charAt(pos) > '9') {
                    throw new IllegalArgumentException("Expected digit after decimal point at index " + pos);
                }
                while (pos < len && src.charAt(pos) >= '0' && src.charAt(pos) <= '9') {
                    pos++;
                }
            }

            if (pos < len && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < len && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                    pos++;
                }
                if (pos >= len || src.charAt(pos) < '0' || src.charAt(pos) > '9') {
                    throw new IllegalArgumentException("Expected exponent digit at index " + pos);
                }
                while (pos < len && src.charAt(pos) >= '0' && src.charAt(pos) <= '9') {
                    pos++;
                }
            }

            String token = src.substring(start, pos);
            if (!isFloat) {
                try {
                    return Long.valueOf(Long.parseLong(token));
                } catch (NumberFormatException ignored) {
                    // Fall through to Double for very large integers
                }
            }
            try {
                double d = Double.parseDouble(token);
                if (Double.isInfinite(d) || Double.isNaN(d)) {
                    throw new IllegalArgumentException("Number out of range: " + token);
                }
                return Double.valueOf(d);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid number: " + token, e);
            }
        }
    }
}
