package com.tinride.auth;

import com.tinride.user.User;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Service;

/**
 * Stateless tokens: nothing about them is stored. Both carry the user, their role, the account's token version and
 * the phone (device) they were issued to. The access token (15 min) is checked by signature and expiry only; the
 * refresh token (30 days from login, never extended) is signed with its own key and only accepted by /auth/refresh,
 * which also compares version and device with the account (one phone per account, logout, suspension).
 */
@Service
public class TokenService {

    public static final String ISSUER = "tinride";
    public static final String ROLE_CLAIM = "role";
    public static final String VERSION_CLAIM = "ver";
    public static final String DEVICE_CLAIM = "dev";
    public static final String TYPE_CLAIM = "typ";
    static final String ACCESS = "access";
    static final String REFRESH = "refresh";

    private final JwtEncoder accessEncoder;
    private final JwtEncoder refreshEncoder;
    private final JwtDecoder refreshDecoder;
    private final AuthProperties properties;
    private final Clock clock;

    public TokenService(TokenKeys keys, AuthProperties properties, Clock clock) {
        this.accessEncoder = keys.accessEncoder();
        this.refreshEncoder = keys.refreshEncoder();
        this.properties = properties;
        this.clock = clock;
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(keys.refreshKey()).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(validators(REFRESH, clock));
        this.refreshDecoder = decoder;
    }

    public String accessToken(User user, String deviceId) {
        Instant now = clock.instant();
        return accessEncoder.encode(params(claims(user, deviceId, ACCESS, now, now.plus(properties.accessTokenTtl())))).getTokenValue();
    }

    /** 30 days from [loginAt]: refreshing never moves it, so the app logs out to Login after that. */
    public String refreshToken(User user, String deviceId, Instant loginAt) {
        return refreshEncoder.encode(params(claims(user, deviceId, REFRESH, loginAt, loginAt.plus(properties.refreshTokenTtl())))).getTokenValue();
    }

    /** The refresh token's claims, or null when it's forged, expired or not a refresh token. */
    public Jwt readRefresh(String token) {
        try {
            return refreshDecoder.decode(token);
        } catch (JwtException e) {
            return null;
        }
    }

    private static JwtClaimsSet claims(User user, String deviceId, String type, Instant issued, Instant expires) {
        return JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(user.getId().toString())
                .issuedAt(issued)
                .expiresAt(expires)
                .claim(ROLE_CLAIM, user.getRole().name())
                .claim(VERSION_CLAIM, user.getTokenVersion())
                .claim(DEVICE_CLAIM, deviceId)
                .claim(TYPE_CLAIM, type)
                .build();
    }

    private static JwtEncoderParameters params(JwtClaimsSet claims) {
        return JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims);
    }

    /** Expiry (against the app's clock), issuer, and the token's type: an access token is never a refresh token. */
    static OAuth2TokenValidator<Jwt> validators(String type, Clock clock) {
        JwtTimestampValidator expiry = new JwtTimestampValidator();
        expiry.setClock(clock);
        OAuth2TokenValidator<Jwt> rightType = jwt -> type.equals(jwt.getClaimAsString(TYPE_CLAIM))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Wrong token type", null));
        return new DelegatingOAuth2TokenValidator<>(List.of(expiry, new JwtIssuerValidator(ISSUER), rightType));
    }
}
