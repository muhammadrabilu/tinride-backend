package com.tinride.auth;

import com.tinride.common.ApiException;
import org.springframework.http.HttpStatus;

/**
 * The session was ended by a login on another device. The 401 carries [HEADER]: 1, which the apps check on every
 * response to show "You logged in on another device" (SessionEnd in the phone app).
 */
public class SessionReplacedException extends ApiException {

    public static final String HEADER = "x-session-replaced";
    public static final String MESSAGE = "Your Tin Ride account is now active on another phone. Log in again to use it here.";

    public SessionReplacedException() {
        super(HttpStatus.UNAUTHORIZED, MESSAGE);
    }
}
