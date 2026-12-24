package com.tinride.place;

import com.tinride.maps.GeoPoint;
import com.tinride.maps.MapsClient;

/** A place as the apps send and read it (docs/api/rides.md): id is Google's place ID when it came from search. */
public record PlaceDto(String id, String name, String address, Double lat, Double lng) {

    public static PlaceDto of(MapsClient.FoundPlace p) {
        return new PlaceDto(p.placeId(), p.name(), p.address(),
                p.position() == null ? null : p.position().lat(), p.position() == null ? null : p.position().lng());
    }

    public GeoPoint position() {
        return lat == null || lng == null ? null : new GeoPoint(lat, lng);
    }
}
