package com.tinride.ride;

import com.tinride.user.User;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.ColumnDefault;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A city ride, from booking to the end. [version] makes concurrent changes (two drivers, a cancel during an accept)
 * fail instead of overwriting each other.
 */
@Entity
@Table(name = "rides", indexes = {@Index(columnList = "status"), @Index(columnList = "passenger_id, status"),
        @Index(columnList = "driver_id, status")})
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Ride {

    @Id
    @GeneratedValue
    private UUID id;

    @Version
    private long version;

    @ManyToOne(optional = false)
    private User passenger;

    @ManyToOne
    private User driver;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RideStatus status;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "placeId", column = @Column(name = "pickup_place_id")),
            @AttributeOverride(name = "name", column = @Column(name = "pickup_name")),
            @AttributeOverride(name = "address", column = @Column(name = "pickup_address")),
            @AttributeOverride(name = "lat", column = @Column(name = "pickup_lat")),
            @AttributeOverride(name = "lng", column = @Column(name = "pickup_lng"))})
    private RidePlace pickup;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "placeId", column = @Column(name = "dropoff_place_id")),
            @AttributeOverride(name = "name", column = @Column(name = "dropoff_name")),
            @AttributeOverride(name = "address", column = @Column(name = "dropoff_address")),
            @AttributeOverride(name = "lat", column = @Column(name = "dropoff_lat")),
            @AttributeOverride(name = "lng", column = @Column(name = "dropoff_lng"))})
    private RidePlace dropoff;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Vehicle vehicle;

    private boolean goAndCome;

    /** The fare quoted at booking, naira, booking fee included. */
    private long quotedFare;

    /** The waiting fee in force at booking: a later change in the admin app doesn't change this ride's price. */
    @ColumnDefault("25")
    private long waitingFeePerMinute;

    private int distanceMeters;

    private int durationSeconds;

    /** Google's encoded polyline of the road route, for the apps' maps. */
    @Column(columnDefinition = "text")
    private String routePolyline;

    /** Told to the driver at pickup; the driver enters it to start the trip. */
    @Column(nullable = false, length = 4)
    private String pin;

    private Instant createdAt;
    /** When the current search began (booking, or a driver cancelling); the no-driver timeout counts from here. */
    private Instant searchStartedAt;
    private Instant acceptedAt;
    private Instant arrivedAt;
    private Instant startedAt;
    private Instant completedAt;
    private Instant cancelledAt;
    private String cancelReason;

    /** Cancelled because no driver could take it (not by anyone): the passenger's app offers Try again. */
    @ColumnDefault("false")
    private boolean noDriverFound;

    /** The driver this ride is offered to now, and until when. */
    private UUID offeredTo;
    private Instant offerExpiresAt;

    /** Drivers who skipped it, let an offer run out, or cancelled it: not offered it again. */
    @ElementCollection
    @CollectionTable(name = "ride_skipped_drivers")
    @Column(name = "driver_id")
    private Set<UUID> skippedDrivers = new HashSet<>();

    private boolean driverVerified;

    private boolean sos;

    /** Set at completion: the fare with waiting fees, and Tin Ride's 13%. */
    private Long finalFare;
    private Long commission;

    public Ride(User passenger, RidePlace pickup, RidePlace dropoff, Vehicle vehicle, boolean goAndCome, long quotedFare,
                long waitingFeePerMinute, int distanceMeters, int durationSeconds, String routePolyline, String pin, Instant now) {
        this.waitingFeePerMinute = waitingFeePerMinute;
        this.passenger = passenger;
        this.pickup = pickup;
        this.dropoff = dropoff;
        this.vehicle = vehicle;
        this.goAndCome = goAndCome;
        this.quotedFare = quotedFare;
        this.distanceMeters = distanceMeters;
        this.durationSeconds = durationSeconds;
        this.routePolyline = routePolyline;
        this.pin = pin;
        this.status = RideStatus.SEARCHING;
        this.createdAt = now;
        this.searchStartedAt = now;
    }

    /** The fare plus waiting fees so far (until the trip starts). */
    public long fareSoFar(Instant now) {
        if (finalFare != null) return finalFare;
        if (arrivedAt == null) return quotedFare;
        Instant waitedUntil = startedAt != null ? startedAt : now;
        return quotedFare + FareRules.waitingFee(waitedUntil.getEpochSecond() - arrivedAt.getEpochSecond(), waitingFeePerMinute);
    }

    public void clearOffer() {
        offeredTo = null;
        offerExpiresAt = null;
    }
}
