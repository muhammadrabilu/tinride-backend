package com.tinride.maps;

import java.util.List;

/** What the backend needs from a maps provider. Google in production; a fake in tests. */
public interface MapsClient {

    /** Places matching what the passenger typed; no coordinates yet ([details] adds them). */
    List<FoundPlace> search(String query, String sessionToken);

    /** The place's name, address and position; ends the autocomplete session for billing. */
    FoundPlace details(String placeId, String sessionToken);

    /** The street or landmark at a position (the passenger's "current location"). */
    FoundPlace reverse(GeoPoint point);

    /** The driving route: road distance, time with traffic, and the line to draw. */
    Route route(GeoPoint from, GeoPoint to);

    record FoundPlace(String placeId, String name, String address, GeoPoint position) {
    }

    /** @param polyline Google's encoded polyline, drawn by the apps */
    record Route(int distanceMeters, int durationSeconds, String polyline) {
    }
}
