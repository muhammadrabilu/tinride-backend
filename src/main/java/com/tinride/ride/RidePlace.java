package com.tinride.ride;

import com.tinride.maps.GeoPoint;
import com.tinride.place.PlaceDto;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** A pickup or drop-off as booked: name, address and position at the time. */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RidePlace {

    private String placeId;
    private String name;
    private String address;
    private double lat;
    private double lng;

    public static RidePlace of(PlaceDto p) {
        RidePlace r = new RidePlace();
        r.placeId = p.id();
        r.name = p.name();
        r.address = p.address();
        r.lat = p.lat();
        r.lng = p.lng();
        return r;
    }

    public PlaceDto dto() {
        return new PlaceDto(placeId, name, address, lat, lng);
    }

    public GeoPoint position() {
        return new GeoPoint(lat, lng);
    }
}
