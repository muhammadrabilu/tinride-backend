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

    private final DriverProfileRepository drivers;
    private final RideRepository rides;
    private final Clock clock;

    public DriverPool(DriverProfileRepository drivers, RideRepository rides, Clock clock) {
        this.drivers = drivers;
        this.rides = rides;
        this.clock = clock;
    }

    public List<DriverProfile> couldTake(Ride r, Instant now) {
        return drivers.findByApprovedTrueAndOnlineTrueAndVehicleTypeAndLastSeenAtAfter(r.getVehicle(), now.minus(RideService.SEEN_RECENTLY))
                .stream()
                .filter(d -> !r.getSkippedDrivers().contains(d.getUserId()))
                .filter(d -> !rides.existsByDriverIdAndStatusIn(d.getUserId(), RideStatus.WITH_DRIVER))
                .toList();
    }

    public boolean anyoneCouldTake(Ride r) {
        return !couldTake(r, clock.instant()).isEmpty();
    }
}
