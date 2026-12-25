package com.tinride.rating;

import com.tinride.common.ApiResponse;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Rating a trip: the passenger rates the driver, the driver rates the passenger. */
@RestController
public class RatingController {

    private final RatingService ratings;

    public RatingController(RatingService ratings) {
        this.ratings = ratings;
    }

    @PostMapping("/rides/{rideId}/rating")
    public ApiResponse<RatingDtos.MyRating> byPassenger(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId,
                                                        @RequestBody RatingDtos.RateBody body) {
        return ApiResponse.ok("Thanks for rating your trip.", ratings.rateAsPassenger(UUID.fromString(jwt.getSubject()), rideId, body));
    }

    @PostMapping("/driver/trips/{rideId}/rating")
    public ApiResponse<RatingDtos.MyRating> byDriver(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID rideId,
                                                     @RequestBody RatingDtos.RateBody body) {
        return ApiResponse.ok("Thanks for rating your passenger.", ratings.rateAsDriver(UUID.fromString(jwt.getSubject()), rideId, body));
    }
}
