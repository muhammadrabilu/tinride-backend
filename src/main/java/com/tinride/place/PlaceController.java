package com.tinride.place;

import com.tinride.common.ApiResponse;
import com.tinride.ride.Ride;
import com.tinride.ride.RideRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Places for booking (designs 19, 20): search, recent, saved, and naming the current position. */
@RestController
@RequestMapping("/places")
public class PlaceController {

    private final PlaceService places;
    private final RideRepository rides;

    public PlaceController(PlaceService places, RideRepository rides) {
        this.places = places;
        this.rides = rides;
    }

    /** Google place suggestions; coordinates are looked up when one is used for a fare. */
    @GetMapping("/search")
    public ApiResponse<List<PlaceDto>> search(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "") String q) {
        return ApiResponse.ok("Places found.", places.search(UUID.fromString(jwt.getSubject()), q));
    }

    /** The passenger's recent drop-offs and pickups, newest first, each once. */
    @GetMapping("/recent")
    @Transactional(readOnly = true)
    public ApiResponse<List<PlaceDto>> recent(@AuthenticationPrincipal Jwt jwt) {
        Map<String, PlaceDto> seen = new LinkedHashMap<>();
        for (Ride r : rides.findTop20ByPassengerIdOrderByCreatedAtDesc(UUID.fromString(jwt.getSubject()))) {
            for (PlaceDto p : List.of(r.getDropoff().dto(), r.getPickup().dto())) {
                seen.putIfAbsent(p.id() != null ? p.id() : p.lat() + "," + p.lng(), p);
            }
        }
        return ApiResponse.ok("Your recent places.", seen.values().stream().limit(8).toList());
    }

    /** Home, Office…: none until saving places is added; the app shows "Set" chips. */
    @GetMapping("/saved")
    public ApiResponse<List<Object>> saved() {
        return ApiResponse.ok("Your saved places.", List.of());
    }

    /** Where the passenger is now, named (pickup defaults to it). */
    @GetMapping("/reverse")
    public ApiResponse<PlaceDto> reverse(@RequestParam double lat, @RequestParam double lng) {
        return ApiResponse.ok("Your location.", places.reverse(lat, lng));
    }
}
