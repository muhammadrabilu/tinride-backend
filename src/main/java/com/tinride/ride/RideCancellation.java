package com.tinride.ride;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * A driver cancelled a ride they had accepted. The ride goes back to other drivers (and may be finished by one), so
 * this is what keeps it in the cancelling driver's Trips as Cancelled.
 */
@Entity
@Immutable
@Table(name = "ride_cancellations", indexes = @Index(name = "ix_ride_cancellations_driver", columnList = "driverId"))
public class RideCancellation {

    @Id
    @GeneratedValue
    private UUID id;
    @Column(nullable = false)
    private UUID rideId;
    @Column(nullable = false)
    private UUID driverId;
    @Column(nullable = false)
    private Instant at;

    protected RideCancellation() {
    }

    public RideCancellation(UUID rideId, UUID driverId, Instant at) {
        this.rideId = rideId;
        this.driverId = driverId;
        this.at = at;
    }

    public UUID getRideId() { return rideId; }
    public UUID getDriverId() { return driverId; }
    public Instant getAt() { return at; }
}
