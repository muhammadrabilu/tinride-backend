package com.tinride.ride;

import com.tinride.common.ApiException;
import com.tinride.common.ApiResponse;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The driver's work (docs/api/driver.md in the app repo). Driver accounts only (SecurityConfig). */
@RestController
@RequestMapping("/driver")
public class DriverController {

    private final DispatchService dispatch;

    public DriverController(DispatchService dispatch) {
        this.dispatch = dispatch;
    }

    @GetMapping("/summary")
    public ApiResponse<RideDtos.DriverSummary> summary(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok("Your day.", dispatch.summary(id(jwt)));
    }

    @PostMapping("/availability")
    public ApiResponse<RideDtos.DriverSummary> availability(@AuthenticationPrincipal Jwt jwt, @RequestBody RideDtos.AvailabilityBody body) {
        boolean online = body != null && Boolean.TRUE.equals(body.online());
        return ApiResponse.ok(online ? "You're online." : "You're offline.", dispatch.setOnline(id(jwt), online));
    }

    /** Sent every few seconds while online, for the passenger's map and to offer rides to the nearest driver. */
    @PostMapping("/location")
    public ApiResponse<Void> location(@AuthenticationPrincipal Jwt jwt, @RequestBody RideDtos.LocationBody body) {
        dispatch.location(id(jwt), body);
        return ApiResponse.ok("Location saved.", null);
    }

    /** Polled every 5 s while online: the ride offered now, or data null. */
    @GetMapping("/requests/next")
    public ApiResponse<RideDtos.RideRequestView> next(@AuthenticationPrincipal Jwt jwt) {
        RideDtos.RideRequestView request;
        try {
            request = dispatch.next(id(jwt));
        } catch (ObjectOptimisticLockingFailureException e) {
            // Another driver's poll changed the same ride at that moment: nothing for this poll, the next one sees it
            request = null;
        }
        return ApiResponse.ok(request == null ? "No requests right now." : "New ride request.", request);
    }

    @PostMapping("/requests/{rideId}/accept")
    public ApiResponse<Void> accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId) {
        try {
            dispatch.accept(id(jwt), rideId);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new ApiException(HttpStatus.CONFLICT, "This request is no longer available.");
        }
        return ApiResponse.ok("Ride accepted. Head to the pickup.", null);
    }

    @PostMapping("/requests/{rideId}/skip")
    public ApiResponse<Void> skip(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId) {
        dispatch.skip(id(jwt), rideId);
        return ApiResponse.ok("Request skipped.", null);
    }

    /** data null when the driver has no trip. */
    @GetMapping("/trip")
    public ApiResponse<RideDtos.DriverTripView> trip(@AuthenticationPrincipal Jwt jwt) {
        RideDtos.DriverTripView trip = dispatch.trip(id(jwt));
        return ApiResponse.ok(trip == null ? "No trip right now." : "Your trip.", trip);
    }

    /** arrived, start (with the passenger's PIN), complete, cancel, sos. */
    @PostMapping("/trip/{rideId}/{action}")
    public ApiResponse<RideDtos.DriverTripView> act(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId,
                                                    @PathVariable String action, @RequestBody(required = false) RideDtos.PinBody body) {
        RideDtos.DriverTripView trip;
        try {
            trip = dispatch.act(id(jwt), rideId, action, body == null ? null : body.pin());
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new ApiException(HttpStatus.CONFLICT, "The passenger just changed this ride. Check the trip and try again.");
        }
        String message = switch (action) {
            case "arrived" -> "The passenger knows you're here.";
            case "start" -> "Trip started.";
            case "complete" -> "Trip complete. Collect the fare from the passenger.";
            case "cancel" -> "Trip cancelled. We're finding the passenger another driver.";
            case "sos" -> "Tin Ride has been alerted.";
            default -> "Done.";
        };
        return ApiResponse.ok(message, trip);
    }

    @GetMapping("/id-card")
    public ApiResponse<RideDtos.DriverIdCard> idCard(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok("Your Tin Ride ID.", dispatch.idCard(id(jwt)));
    }

    @GetMapping("/onboarding")
    public ApiResponse<RideDtos.DriverOnboarding> onboarding(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok("Your registration.", dispatch.onboarding(id(jwt)));
    }

    private static UUID id(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
