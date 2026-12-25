package com.tinride;

import com.tinride.auth.OtpChannel;
import com.tinride.auth.OtpSender;
import com.tinride.maps.GeoPoint;
import com.tinride.maps.MapsClient;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** A real PostgreSQL in Docker, codes caught instead of sent, and a clock tests can move forward. */
@TestConfiguration(proxyBeanMethods = false)
public class TestSupport {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:17-alpine");
    }

    @Bean
    @Primary
    CapturedCodes capturedCodes() {
        return new CapturedCodes();
    }

    @Bean
    @Primary
    TestClock testClock() {
        return new TestClock();
    }

    @Bean
    @Primary
    FakePush fakePush() {
        return new FakePush();
    }

    /** Pushes captured instead of sent: (token, message), in order. */
    public static class FakePush implements com.tinride.push.PushSender {
        public final java.util.List<java.util.Map.Entry<String, com.tinride.push.PushMessage>> sent =
                java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        @Override
        public Result send(String token, com.tinride.push.PushMessage message) {
            sent.add(java.util.Map.entry(token, message));
            return Result.SENT;
        }

        public java.util.List<com.tinride.push.PushMessage> to(String token) {
            synchronized (sent) {
                return sent.stream().filter(e -> e.getKey().equals(token)).map(java.util.Map.Entry::getValue).toList();
            }
        }
    }

    @Bean
    @Primary
    FakeMaps fakeMaps() {
        return new FakeMaps();
    }

    /**
     * Google stand-in. A few Jos places; every route is 5.2 km and 14 minutes, so a car at normal demand is ₦1,102
     * (the spec's example without high demand). Counts detail lookups, to check coordinates are cached.
     */
    public static class FakeMaps implements MapsClient {
        public static final Map<String, FoundPlace> PLACES = Map.of(
                "gp_market", new FoundPlace("gp_market", "Jos Main Market", "Ahmadu Bello Way, Jos North", new GeoPoint(9.9285, 8.8921)),
                "gp_terminus", new FoundPlace("gp_terminus", "Terminus", "Jos North", new GeoPoint(9.9230, 8.8890)),
                "gp_rayfield", new FoundPlace("gp_rayfield", "Rayfield", "Jos South", new GeoPoint(9.8300, 8.9000)));
        public final AtomicInteger detailCalls = new AtomicInteger();

        @Override
        public List<FoundPlace> search(String query, String sessionToken) {
            String q = query.toLowerCase();
            return PLACES.values().stream().filter(p -> p.name().toLowerCase().contains(q))
                    .map(p -> new FoundPlace(p.placeId(), p.name(), p.address(), null)).toList();
        }

        @Override
        public FoundPlace details(String placeId, String sessionToken) {
            detailCalls.incrementAndGet();
            FoundPlace p = PLACES.get(placeId);
            if (p == null) throw new com.tinride.common.ApiException(org.springframework.http.HttpStatus.NOT_FOUND, "No such place.");
            return p;
        }

        @Override
        public FoundPlace reverse(GeoPoint point) {
            return new FoundPlace("gp_here", "Bauchi Road", "Bauchi Road, Jos North, Plateau", point);
        }

        @Override
        public Route route(GeoPoint from, GeoPoint to) {
            return new Route(5200, 840, "fake_polyline");
        }
    }

    /** The last code sent to each number. */
    public static class CapturedCodes implements OtpSender {
        private final Map<String, String> last = new ConcurrentHashMap<>();

        @Override
        public OtpChannel send(String phoneNumber, String code, OtpChannel channel) {
            last.put(phoneNumber, code);
            return channel;
        }

        public String lastFor(String phoneNumber) {
            return last.get(phoneNumber);
        }
    }

    public static class TestClock extends Clock {
        private volatile Instant now = Instant.parse("2027-01-04T09:00:00Z");

        public void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
