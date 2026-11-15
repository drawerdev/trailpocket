// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

/**
 * Immutable model representing a single turn-by-turn navigation cue along a route.
 */
public final class TurnCue {

    /**
     * Supported turn maneuver categories.
     */
    public enum Maneuver {
        START,
        STRAIGHT,
        SLIGHT_LEFT,
        LEFT,
        SHARP_LEFT,
        SLIGHT_RIGHT,
        RIGHT,
        SHARP_RIGHT,
        UTURN,
        ROUNDABOUT,
        ARRIVE
    }

    private final double lat;
    private final double lon;
    private final int trackIndex;
    private final Maneuver maneuver;
    private final String instruction;
    private final String streetName;
    private final double distanceFromStartMeters;

    /**
     * Creates a new immutable {@link TurnCue}.
     *
     * @param lat                     latitude in degrees
     * @param lon                     longitude in degrees
     * @param trackIndex              nearest index in the parent route's track points, or {@code -1} if unmapped
     * @param maneuver                turn maneuver type (defaults to {@link Maneuver#STRAIGHT} if {@code null})
     * @param instruction             human-readable instruction text ({@code null} normalized to {@code ""})
     * @param streetName              street or path name ({@code null} normalized to {@code ""})
     * @param distanceFromStartMeters cumulative route distance from start in meters
     */
    public TurnCue(
            double lat,
            double lon,
            int trackIndex,
            Maneuver maneuver,
            String instruction,
            String streetName,
            double distanceFromStartMeters) {
        this.lat = lat;
        this.lon = lon;
        this.trackIndex = trackIndex;
        this.maneuver = maneuver != null ? maneuver : Maneuver.STRAIGHT;
        this.instruction = instruction != null ? instruction : "";
        this.streetName = streetName != null ? streetName : "";
        this.distanceFromStartMeters = distanceFromStartMeters;
    }

    public double getLat() {
        return lat;
    }

    public double getLon() {
        return lon;
    }

    public int getTrackIndex() {
        return trackIndex;
    }

    public Maneuver getManeuver() {
        return maneuver;
    }

    public String getInstruction() {
        return instruction;
    }

    public String getStreetName() {
        return streetName;
    }

    public double getDistanceFromStartMeters() {
        return distanceFromStartMeters;
    }

    /**
     * Returns a copy of this cue mapped to the specified track point index and distance from start.
     *
     * @param newTrackIndex              mapped track point index
     * @param newDistanceFromStartMeters cumulative distance from start in meters
     * @return new {@link TurnCue} instance with updated track position
     */
    public TurnCue withTrackPosition(int newTrackIndex, double newDistanceFromStartMeters) {
        return new TurnCue(
                lat,
                lon,
                newTrackIndex,
                maneuver,
                instruction,
                streetName,
                newDistanceFromStartMeters);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TurnCue)) {
            return false;
        }
        TurnCue other = (TurnCue) o;
        return Double.compare(other.lat, lat) == 0
                && Double.compare(other.lon, lon) == 0
                && trackIndex == other.trackIndex
                && Double.compare(other.distanceFromStartMeters, distanceFromStartMeters) == 0
                && maneuver == other.maneuver
                && instruction.equals(other.instruction)
                && streetName.equals(other.streetName);
    }

    @Override
    public int hashCode() {
        int result = 17;
        long temp = Double.doubleToLongBits(lat);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        temp = Double.doubleToLongBits(lon);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        result = 31 * result + trackIndex;
        result = 31 * result + maneuver.hashCode();
        result = 31 * result + instruction.hashCode();
        result = 31 * result + streetName.hashCode();
        temp = Double.doubleToLongBits(distanceFromStartMeters);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        return result;
    }

    @Override
    public String toString() {
        return "TurnCue{"
                + "lat=" + lat
                + ", lon=" + lon
                + ", trackIndex=" + trackIndex
                + ", maneuver=" + maneuver
                + ", instruction='" + instruction + '\''
                + ", streetName='" + streetName + '\''
                + ", distanceFromStartMeters=" + distanceFromStartMeters
                + '}';
    }
}
