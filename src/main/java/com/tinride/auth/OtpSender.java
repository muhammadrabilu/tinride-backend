package com.tinride.auth;

/** Delivers a login code. The SMS/WhatsApp provider plugs in here. */
public interface OtpSender {

    void send(String phoneNumber, String code, OtpChannel channel);
}
