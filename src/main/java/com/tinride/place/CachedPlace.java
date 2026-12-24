package com.tinride.place;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Coordinates looked up from a Google place ID, so a place chosen again isn't paid for again. Google's terms allow
 * keeping place IDs for good but coordinates for at most 30 days, so older ones are looked up again.
 */
@Entity
@Table(name = "place_cache")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CachedPlace {

    @Id
    private String placeId;

    private String name;

    private String address;

    private double lat;

    private double lng;

    private Instant fetchedAt;

    public CachedPlace(String placeId) {
        this.placeId = placeId;
    }
}
