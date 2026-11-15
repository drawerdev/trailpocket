// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/**
 * Immutable model representing a user-saved map bookmark or pinned location.
 */
public final class BookmarkItem {

    private final String id;
    private final String name;
    private final String note;
    private final double lat;
    private final double lon;
    private final long createdAtMs;

    /**
     * Creates a new immutable {@link BookmarkItem}.
     *
     * @param id          unique identifier ({@code null} normalized to {@code ""})
     * @param name        display title ({@code null} normalized to {@code ""})
     * @param note        optional user note ({@code null} normalized to {@code ""})
     * @param lat         latitude in degrees
     * @param lon         longitude in degrees
     * @param createdAtMs creation timestamp in epoch milliseconds
     */
    public static boolean isValidCoordinate(double lat, double lon) {
        return !Double.isNaN(lat)
                && !Double.isInfinite(lat)
                && !Double.isNaN(lon)
                && !Double.isInfinite(lon)
                && lat >= -90.0
                && lat <= 90.0
                && lon >= -180.0
                && lon <= 180.0;
    }

    public BookmarkItem(String id, String name, String note, double lat, double lon, long createdAtMs) {
        if (!isValidCoordinate(lat, lon)) {
            throw new IllegalArgumentException("Invalid bookmark coordinate: " + lat + "," + lon);
        }
        this.id = id != null ? id : "";
        this.name = name != null ? name : "";
        this.note = note != null ? note : "";
        this.lat = lat;
        this.lon = lon;
        this.createdAtMs = createdAtMs;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getNote() {
        return note;
    }

    public double getLat() {
        return lat;
    }

    public double getLon() {
        return lon;
    }

    public long getCreatedAtMs() {
        return createdAtMs;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BookmarkItem)) {
            return false;
        }
        BookmarkItem other = (BookmarkItem) o;
        return Double.compare(other.lat, lat) == 0
                && Double.compare(other.lon, lon) == 0
                && createdAtMs == other.createdAtMs
                && id.equals(other.id)
                && name.equals(other.name)
                && note.equals(other.note);
    }

    @Override
    public int hashCode() {
        int result = 17;
        result = 31 * result + id.hashCode();
        result = 31 * result + name.hashCode();
        result = 31 * result + note.hashCode();
        long temp = Double.doubleToLongBits(lat);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        temp = Double.doubleToLongBits(lon);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        result = 31 * result + (int) (createdAtMs ^ (createdAtMs >>> 32));
        return result;
    }

    @Override
    public String toString() {
        return "BookmarkItem{"
                + "id='" + id + '\''
                + ", name='" + name + '\''
                + ", note='" + note + '\''
                + ", lat=" + lat
                + ", lon=" + lon
                + ", createdAtMs=" + createdAtMs
                + '}';
    }
}
