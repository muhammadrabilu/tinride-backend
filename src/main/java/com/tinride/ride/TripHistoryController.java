package com.tinride.ride;

import com.tinride.common.ApiResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Trip history: the driver's Trips (/driver/**, drivers only), the passenger's Activity and trip details
 * (/rides/**, passengers only; /activity, any login, their own rides as a passenger). docs/api/driver.md, activity.md.
 */
@RestController
public class TripHistoryController {

    private final TripHistoryService history;

    public TripHistoryController(TripHistoryService history) {
        this.history = history;
    }

    @GetMapping("/driver/trips")
    public ApiResponse<TripDtos.DriverTrips> driverTrips(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "all") String filter,
                                                         @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.ok("Your trips.", history.driverTrips(id(jwt), filter, page));
    }

    @GetMapping("/driver/trips/{rideId}")
    public ApiResponse<TripDtos.TripDetails> driverTrip(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId) {
        return ApiResponse.ok("Trip.", history.driverTrip(id(jwt), rideId));
    }

    /** tab trips: finished rides; aika, scheduled and receipts have nothing yet (empty lists). */
    @GetMapping("/activity")
    public ApiResponse<List<TripDtos.ActivityItem>> activity(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "trips") String tab,
                                                             @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.ok("Your activity.", "trips".equalsIgnoreCase(tab) ? history.passengerTrips(id(jwt), page) : List.of());
    }

    @GetMapping("/rides/{rideId}/details")
    public ApiResponse<TripDtos.TripDetails> passengerTrip(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId) {
        return ApiResponse.ok("Trip.", history.passengerTrip(id(jwt), rideId));
    }

    private static UUID id(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
