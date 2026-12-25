package com.tinride.rating;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * One side's rating of a completed ride: one per side per ride, never changed (@Immutable). Neither side sees the
 * other's rating of a single trip, only the average.
 */
@Entity
@Immutable
@Table(name = "ride_ratings", uniqueConstraints = @UniqueConstraint(columnNames = {"ride_id", "side"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RideRating {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "ride_id", nullable = false)
    private UUID rideId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RatingSide side;

    @Column(nullable = false)
    private UUID raterId;

    @Column(nullable = false)
    private UUID ratedId;

    @Column(nullable = false)
    private int stars;

    /** Comma-separated, from [RatingSide.tags]. */
    @Column(length = 200)
    private String tags;

    @Column(length = 300)
    private String note;

    @Column(nullable = false)
    private Instant at;

    public RideRating(UUID rideId, RatingSide side, UUID raterId, UUID ratedId, int stars, String tags, String note, Instant at) {
        this.rideId = rideId;
        this.side = side;
        this.raterId = raterId;
        this.ratedId = ratedId;
        this.stars = stars;
        this.tags = tags;
        this.note = note;
        this.at = at;
    }

    public java.util.List<String> tagList() {
        return tags == null || tags.isBlank() ? java.util.List.of() : java.util.List.of(tags.split(","));
    }
}
