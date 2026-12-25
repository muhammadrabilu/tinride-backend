package com.tinride.ride;

import com.tinride.user.DriverProfile;
import com.tinride.user.DriverProfileRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Which drivers could take a ride: approved, online, polling (app open), the ride's vehicle type, not on a trip, and
 * not one who has already skipped it. Dispatch offers rides from this pool; a ride with nobody left in it is cancelled
 * at once, so the passenger can try again instead of waiting.
 */
@Component
public class DriverPool {

    /** With push, a driver stays available this long with the app in the background (no polls). */
    static final java.time.Duration REACHABLE_BY_PUSH = java.time.Duration.ofHours(1);

    private final DriverProfileRepository drivers;
    private final RideRepository rides;
    private final com.tinride.push.DeviceTokenRepository tokens;
    private final Clock clock;

    public DriverPool(DriverProfileRepository drivers, RideRepository rides, com.tinride.push.DeviceTokenRepository tokens, Clock clock) {
        this.drivers = drivers;
        this.rides = rides;
        this.tokens = tokens;
        this.clock = clock;
    }

    /**
     * Polling (app open) in the last 30 s, or reachable by push: a live notification token and in touch within the
     * hour (the app in the background or the phone locked).
     */
    public List<DriverProfile> couldTake(Ride r, Instant now) {
        Instant polling = now.minus(RideService.SEEN_RECENTLY);
        return drivers.findByApprovedTrueAndOnlineTrueAndVehicleTypeAndLastSeenAtAfter(r.getVehicle(), now.minus(REACHABLE_BY_PUSH))
                .stream()
                .filter(d -> d.getLastSeenAt().isAfter(polling) || tokens.hasLive(d.getUserId()))
                .filter(d -> !r.getSkippedDrivers().contains(d.getUserId()))
                // Flagged for unpaid commission: no new rides (one already under way is finished)
                .filter(d -> !d.isCommissionFlagged())
                .filter(d -> !rides.existsByDriverIdAndStatusIn(d.getUserId(), RideStatus.WITH_DRIVER))
                .toList();
    }

    public boolean anyoneCouldTake(Ride r) {
        return !couldTake(r, clock.instant()).isEmpty();
    }
}
