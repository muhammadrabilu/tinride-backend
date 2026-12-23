package com.tinride.auth;

import jakarta.validation.constraints.NotBlank;
import java.util.List;

/** Request bodies for /auth (docs/api/auth.md in the app repo). */
public final class AuthRequests {

    private AuthRequests() {
    }

    /** POST /auth/login. No role: the account's role comes back from /auth/validate-otp and picks the home screen. */
    public record Login(
            @NotBlank(message = "Enter your phone number.") String phoneNumber,
            String channel) {
    }

    /**
     * POST /auth/register: one body for every role, the fields each sign-up screen sends. No role means passenger.
     * Passenger (02): name, state, localGovernment. Driver (03): firstName, lastName, dateOfBirth, gender.
     * Park (11): parkName, ownerName, city, address, vehicles, routes.
     */
    public record Register(
            /** passenger (also when left out), driver or park */
            String role,
            @NotBlank(message = "Enter your phone number.") String phoneNumber,
            String channel,
            String name,
            String state,
            String localGovernment,
            String firstName,
            String lastName,
            String dateOfBirth,
            String gender,
            String parkName,
            String ownerName,
            String city,
            String address,
            Integer vehicles,
            List<String> routes) {
    }

    /** POST /auth/validate-otp */
    public record VerifyCode(
            @NotBlank(message = "Enter your phone number.") String phoneNumber,
            @NotBlank(message = "Enter the code we sent you.") String otp,
            String deviceID) {
    }

    /** POST /auth/refresh: [token] is the refresh token. */
    public record Refresh(@NotBlank(message = "Log in again to continue.") String token) {
    }
}
