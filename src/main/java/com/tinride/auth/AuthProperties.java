package com.tinride.auth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Login settings (tinride.auth.* in application.properties, most from .env).
 *
 * @param jwtSecret      signs access tokens and hashes codes; at least 32 characters (JWT_SECRET)
 * @param accessTokenTtl how long an access token works; the apps refresh it on a 401
 * @param refreshTokenTtl how long a login lasts without entering a new code
 * @param codeTtl        how long a sent code can be entered
 * @param resendWait     the wait before another code for the same number (the apps count it down)
 * @param codesPerHour   codes one number can get in an hour, against SMS cost and abuse
 * @param maxAttempts    wrong codes before the code stops working
 * @param adminPhone     created as an admin account at start-up if no account has it (ADMIN_PHONE); admins can't sign up
 * @param devCode        dev profile only: no code is sent, this one (123456) logs anyone in. Must be empty in prod
 */
@ConfigurationProperties("tinride.auth")
public record AuthProperties(
        String jwtSecret,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        Duration codeTtl,
        Duration resendWait,
        int codesPerHour,
        int maxAttempts,
        String adminPhone,
        String devCode) {

    public AuthProperties {
        if (jwtSecret == null || jwtSecret.length() < 32) {
            throw new IllegalStateException(
                    "Set JWT_SECRET in .env to at least 32 characters, for example from: openssl rand -hex 32");
        }
        if (devCode != null && devCode.isBlank()) devCode = null;
        if (devCode != null && !devCode.matches("\\d{6}")) {
            throw new IllegalStateException("tinride.auth.dev-code must be 6 digits, like 123456.");
        }
    }
}
