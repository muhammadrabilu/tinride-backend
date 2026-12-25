package com.tinride.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * The signing keys, both from JWT_SECRET: access tokens with the secret itself, refresh tokens with a key derived from
 * it (HMAC of a fixed label). Different keys, so a refresh token is never accepted as an access token, or the reverse.
 */
@Component
public class TokenKeys {

    private final SecretKey accessKey;
    private final SecretKey refreshKey;

    public TokenKeys(AuthProperties properties, Hashing hashing) {
        this.accessKey = new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.refreshKey = new SecretKeySpec(hashing.hash("refresh-token-key").getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public SecretKey accessKey() {
        return accessKey;
    }

    public SecretKey refreshKey() {
        return refreshKey;
    }

    JwtEncoder accessEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(accessKey));
    }

    JwtEncoder refreshEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(refreshKey));
    }
}
