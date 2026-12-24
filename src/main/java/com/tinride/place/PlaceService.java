package com.tinride.place;

import com.tinride.common.ApiException;
import com.tinride.maps.GeoPoint;
import com.tinride.maps.MapsClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Place search, coordinates for a chosen place, and naming the passenger's current position. */
@Service
public class PlaceService {

    private static final Duration KEEP_COORDINATES = Duration.ofDays(30);
    /** Google ends an autocomplete session after a few minutes; start a new one after this. */
    private static final Duration SESSION_IDLE = Duration.ofMinutes(3);

    private final MapsClient maps;
    private final CachedPlaceRepository cache;
    private final Clock clock;
    /** Each user's current autocomplete session: all their keystrokes plus the place they pick bill as one search. */
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    private record Session(String token, Instant lastUsed) {
    }

    public PlaceService(MapsClient maps, CachedPlaceRepository cache, Clock clock) {
        this.maps = maps;
        this.cache = cache;
        this.clock = clock;
    }

    public List<PlaceDto> search(UUID userId, String query) {
        String q = query == null ? "" : query.trim();
        if (q.length() < 2) return List.of();
        return maps.search(q, session(userId)).stream().map(PlaceDto::of).toList();
    }

    public PlaceDto reverse(double lat, double lng) {
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "We couldn't read your location. Turn on location and try again.");
        }
        return PlaceDto.of(maps.reverse(new GeoPoint(lat, lng)));
    }

    /**
     * The place with its coordinates: as sent when it has them (current location, recent places), otherwise looked up
     * by its Google place ID (from the cache when fresh). This is where a search session ends.
     */
    @Transactional
    public PlaceDto resolve(UUID userId, PlaceDto place, String which) {
        if (place == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose your " + which + ".");
        if (place.position() != null) return place;
        if (place.id() == null || place.id().isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose your " + which + " from the list.");

        Instant now = clock.instant();
        CachedPlace cached = cache.findById(place.id()).orElse(null);
        if (cached == null || cached.getFetchedAt().plus(KEEP_COORDINATES).isBefore(now)) {
            Session s = sessions.remove(userId);
            MapsClient.FoundPlace found = maps.details(place.id(), s == null ? null : s.token());
            if (cached == null) cached = new CachedPlace(place.id());
            cached.setName(found.name());
            cached.setAddress(found.address());
            cached.setLat(found.position().lat());
            cached.setLng(found.position().lng());
            cached.setFetchedAt(now);
            cache.save(cached);
        }
        String name = place.name() == null || place.name().isBlank() ? cached.getName() : place.name();
        return new PlaceDto(place.id(), name, place.address() != null ? place.address() : cached.getAddress(), cached.getLat(), cached.getLng());
    }

    private String session(UUID userId) {
        Instant now = clock.instant();
        Session s = sessions.compute(userId, (id, old) -> old == null || old.lastUsed().plus(SESSION_IDLE).isBefore(now)
                ? new Session(UUID.randomUUID().toString(), now) : new Session(old.token(), now));
        return s.token();
    }
}
