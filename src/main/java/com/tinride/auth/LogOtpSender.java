package com.tinride.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Until an SMS provider is chosen: writes the code to the server log, so testers can log in from the app by reading
 * it (docker compose logs app). Anyone who can read the log can log in as anyone, so replace it before real users.
 */
@Component
public class LogOtpSender implements OtpSender {

    private static final Logger log = LoggerFactory.getLogger(LogOtpSender.class);

    public LogOtpSender() {
        log.warn("Login codes are written to this log, not sent by SMS. Add an SMS provider before real users.");
    }

    @Override
    public void send(String phoneNumber, String code, OtpChannel channel) {
        log.info("Login code for {} (by {}): {}", phoneNumber, channel.label(), code);
    }
}
