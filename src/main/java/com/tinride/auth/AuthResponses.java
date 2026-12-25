package com.tinride.auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tinride.user.UserDto;

/** Response data for /auth. */
public final class AuthResponses {

    private AuthResponses() {
    }

    /**
     * After a code is sent: [resentCount] is the milliseconds before another can be asked for; [sentBy] SMS or
     * WHATSAPP, SMS when WhatsApp couldn't deliver.
     */
    public record CodeSent(long resentCount, String sentBy) {
    }

    /** After the code is entered (with user and refresh token), and after a refresh (token only). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Tokens(String token, String refreshToken, UserDto user) {
    }
}
