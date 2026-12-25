package com.tinride.auth;

import com.tinride.common.ApiException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Sending and checking login codes. The server's limits are the only protection on code requests (the app has no
 * robot check), so they're enforced per number here.
 */
@Service
public class OtpService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OtpService.class);

    private final OtpCodeRepository codes;
    private final OtpSender sender;
    private final Hashing hashing;
    private final AuthProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public OtpService(OtpCodeRepository codes, OtpSender sender, Hashing hashing, AuthProperties properties, Clock clock) {
        this.codes = codes;
        this.sender = sender;
        this.hashing = hashing;
        this.properties = properties;
        this.clock = clock;
    }

    /** A code on its way: [waitMillis] before another can be asked for; [sentBy] SMS when WhatsApp couldn't deliver. */
    public record Sent(long waitMillis, OtpChannel sentBy) {
    }

    /**
     * Sends a new code to [phoneNumber]. When no provider delivers it this throws, and the caller's transaction rolls
     * back the saved code, so a failed send doesn't count against the limits.
     */
    public Sent send(String phoneNumber, OtpChannel channel) {
        Instant now = clock.instant();
        codes.findFirstByPhoneNumberOrderByCreatedAtDesc(phoneNumber).ifPresent(last -> {
            if (last.getCreatedAt().plus(properties.resendWait()).isAfter(now)) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "We sent you a code a moment ago. "
                        + "Try again in " + waitText(Duration.between(now, last.getCreatedAt().plus(properties.resendWait()))) + ".");
            }
        });
        List<OtpCode> lastHour = codes.findByPhoneNumberAndCreatedAtAfterOrderByCreatedAtAsc(phoneNumber, now.minus(Duration.ofHours(1)));
        if (lastHour.size() >= properties.codesPerHour()) {
            Instant freeAt = lastHour.getFirst().getCreatedAt().plus(Duration.ofHours(1));
            // The apps read "in N minutes" from this message to count down (waitFromMessage in the app)
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many codes requested. Try again in " + waitText(Duration.between(now, freeAt)) + ".");
        }

        // Only the newest code works
        codes.findByPhoneNumberAndUsedAtIsNull(phoneNumber).forEach(old -> old.setUsedAt(now));
        // Dev profile: the fixed code, and nothing sent (no SMS costs while testing)
        String code = properties.devCode() != null ? properties.devCode() : "%06d".formatted(random.nextInt(1_000_000));
        codes.save(new OtpCode(phoneNumber, hashing.hash(phoneNumber + ":" + code), now, now.plus(properties.codeTtl()),
                properties.maxAttempts()));
        OtpChannel sentBy = channel;
        if (properties.devCode() != null) {
            log.info("Dev profile: no code sent to {}; log in with {}", phoneNumber, code);
        } else {
            sentBy = sender.send(phoneNumber, code, channel);
        }
        return new Sent(properties.resendWait().toMillis(), sentBy);
    }

    /**
     * Checks [code] against the newest code for [phoneNumber]. A wrong code uses up a try; the caller's transaction
     * must not roll that back when this throws.
     */
    public void verify(String phoneNumber, String code) {
        Instant now = clock.instant();
        OtpCode current = codes.findFirstByPhoneNumberAndUsedAtIsNullOrderByCreatedAtDesc(phoneNumber)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "There's no code waiting for this number. Send a new code."));
        if (current.getExpiresAt().isBefore(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "This code has expired. Send a new code.");
        }
        if (current.getAttemptsLeft() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Too many wrong tries. Send a new code.");
        }
        if (!hashing.hash(phoneNumber + ":" + code.trim()).equals(current.getCodeHash())) {
            int left = current.getAttemptsLeft() - 1;
            current.setAttemptsLeft(left);
            throw new ApiException(HttpStatus.BAD_REQUEST, left == 0
                    ? "That code isn't right, and you have no tries left. Send a new code."
                    : "That code isn't right. You have " + left + (left == 1 ? " try" : " tries") + " left.");
        }
        current.setUsedAt(now);
    }

    /** "a minute", "42 minutes", "2 hours", rounded up: the wording the apps parse. */
    static String waitText(Duration wait) {
        long seconds = Math.max(1, (wait.toMillis() + 999) / 1000);
        if (seconds <= 60) return "a minute";
        long minutes = (seconds + 59) / 60;
        if (minutes < 60) return minutes + " minutes";
        long hours = (minutes + 59) / 60;
        return hours == 1 ? "an hour" : hours + " hours";
    }
}
