package com.tinride.ride;

import com.tinride.common.ApiResponse;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The passenger's rides (docs/api/rides.md in the app repo). Passenger accounts only (SecurityConfig). */
@RestController
@RequestMapping("/rides")
public class RideController {

    private final RideService rides;

    public RideController(RideService rides) {
        this.rides = rides;
    }

    @PostMapping("/estimate")
    public ApiResponse<RideDtos.Estimate> estimate(@AuthenticationPrincipal Jwt jwt, @RequestBody RideDtos.EstimateBody body) {
        return ApiResponse.ok("Fares for this trip.", rides.estimate(id(jwt), body));
    }

    @PostMapping
    public ApiResponse<RideDtos.RideView> book(@AuthenticationPrincipal Jwt jwt, @RequestBody RideDtos.BookBody body) {
        return ApiResponse.ok("Looking for a driver.", rides.book(id(jwt), body));
    }

    /** data null when there's no ride under way. */
    @GetMapping("/active")
    public ApiResponse<RideDtos.RideView> active(@AuthenticationPrincipal Jwt jwt) {
        RideDtos.RideView ride = rides.active(id(jwt));
        return ApiResponse.ok(ride == null ? "No ride under way." : "Your ride.", ride);
    }

    @GetMapping("/{rideId}")
    public ApiResponse<RideDtos.RideView> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId) {
        return ApiResponse.ok("Your ride.", rides.get(id(jwt), rideId));
    }

    @PostMapping("/{rideId}/cancel")
    public ApiResponse<RideDtos.RideView> cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId) {
        return ApiResponse.ok("Ride cancelled.", rides.cancel(id(jwt), rideId));
    }

    @PostMapping("/{rideId}/verify-driver")
    public ApiResponse<RideDtos.DriverCheck> verifyDriver(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId,
                                                          @RequestBody RideDtos.CodeBody body) {
        RideDtos.DriverCheck check = rides.verifyDriver(id(jwt), rideId, body == null ? null : body.code());
        return ApiResponse.ok(check.message(), check);
    }

    private static UUID id(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
