package com.tinride.maps;

/** A position on the map. */
public record GeoPoint(double lat, double lng) {

    /** Straight-line distance in kilometres (haversine). */
    public double kmTo(GeoPoint other) {
        double r = 6371.0;
        double dLat = Math.toRadians(other.lat - lat);
        double dLng = Math.toRadians(other.lng - lng);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(other.lat)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.asin(Math.sqrt(a));
    }
}
