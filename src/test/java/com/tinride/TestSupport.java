package com.tinride;

import com.tinride.auth.OtpChannel;
import com.tinride.auth.OtpSender;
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

    /** The last code sent to each number. */
    public static class CapturedCodes implements OtpSender {
        private final Map<String, String> last = new ConcurrentHashMap<>();

        @Override
        public void send(String phoneNumber, String code, OtpChannel channel) {
            last.put(phoneNumber, code);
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
