package com.tinride.commission;

import com.tinride.auth.Hashing;
import com.tinride.photo.PhotoProperties;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Links to receipts and proofs that open in a browser or PDF viewer without a login (which can't send the app's token),
 * valid for a day. Signed with the server's secret, so a link can't be made up or changed to another receipt.
 */
@Component
public class SignedLinks {

    static final Duration VALID_FOR = Duration.ofDays(1);

    private final Hashing hashing;
    private final String baseUrl;
    private final Clock clock;

    public SignedLinks(Hashing hashing, PhotoProperties photos, Clock clock) {
        this.hashing = hashing;
        this.baseUrl = photos.publicBaseUrl();
        this.clock = clock;
    }

    /** [path] starts with /files/. */
    public String link(String path) {
        long expires = clock.instant().plus(VALID_FOR).getEpochSecond();
        return baseUrl + path + "?e=" + expires + "&s=" + sign(path, expires);
    }

    public boolean valid(String path, long expires, String signature) {
        if (signature == null || clock.instant().getEpochSecond() > expires) return false;
        return MessageDigest.isEqual(sign(path, expires).getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
    }

    private String sign(String path, long expires) {
        return hashing.hash("link:" + path + ":" + expires).substring(0, 32);
    }
}
