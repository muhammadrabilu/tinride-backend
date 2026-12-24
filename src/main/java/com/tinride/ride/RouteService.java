package com.tinride.ride;

import com.tinride.maps.GeoPoint;
import com.tinride.maps.MapsClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * Road routes, kept for a few minutes: booking reuses the estimate's route, so the price doesn't move between the
 * two screens and Google isn't paid twice.
 */
@Service
public class RouteService {

    private static final Duration KEEP = Duration.ofMinutes(10);

    private final MapsClient maps;
    private final Clock clock;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(MapsClient.Route route, Instant at) {
    }

    public RouteService(MapsClient maps, Clock clock) {
        this.maps = maps;
        this.clock = clock;
    }

    public MapsClient.Route route(GeoPoint from, GeoPoint to) {
        Instant now = clock.instant();
        cache.values().removeIf(c -> c.at().plus(KEEP).isBefore(now));
        String key = "%.5f,%.5f>%.5f,%.5f".formatted(from.lat(), from.lng(), to.lat(), to.lng());
        Cached hit = cache.get(key);
        if (hit != null) return hit.route();
        MapsClient.Route route = maps.route(from, to);
        cache.put(key, new Cached(route, now));
        return route;
    }
}
