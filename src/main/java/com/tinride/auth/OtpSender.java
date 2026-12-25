package com.tinride.auth;

/** Delivers a login code; [com.tinride.auth.otp.OtpRouter] picks the provider. */
public interface OtpSender {

    /** Sends [code] to [phoneNumber] (+234…); returns the channel it went by (SMS when WhatsApp couldn't deliver). */
    OtpChannel send(String phoneNumber, String code, OtpChannel channel);
}
