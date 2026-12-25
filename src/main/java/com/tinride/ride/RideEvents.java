package com.tinride.ride;

import java.util.UUID;

/**
 * What happened to a ride, published by the ride services and handled after the change is saved (AFTER_COMMIT):
 * offering it to a driver, and the push notifications (push/Notifier).
 */
public final class RideEvents {

    private RideEvents() {
    }

    /** Booked, skipped, or a driver cancelled: offer it to the next driver now. */
    public record NeedsDriver(UUID rideId) {
    }

    public record Offered(UUID rideId, UUID driverId) {
    }

    public record Accepted(UUID rideId) {
    }

    public record DriverArrived(UUID rideId) {
    }

    public record Completed(UUID rideId) {
    }

    public record NoDriverFound(UUID rideId) {
    }

    /** The driver cancelled; the ride searches again. */
    public record DriverCancelled(UUID rideId) {
    }

    /** The passenger cancelled a ride a driver had accepted. */
    public record PassengerCancelled(UUID rideId, UUID driverId) {
    }
}
