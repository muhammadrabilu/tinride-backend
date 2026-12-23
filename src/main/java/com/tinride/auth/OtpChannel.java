package com.tinride.auth;

import com.tinride.common.ApiException;
import org.springframework.http.HttpStatus;

/** How the code goes out (design 04 Verify). */
public enum OtpChannel {
    SMS("SMS"), WHATSAPP("WhatsApp");

    private final String label;

    OtpChannel(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** SMS when the app doesn't say (the admin app). */
    public static OtpChannel from(String value) {
        if (value == null || value.isBlank()) return SMS;
        for (OtpChannel channel : values()) if (channel.name().equalsIgnoreCase(value.trim())) return channel;
        throw new ApiException(HttpStatus.BAD_REQUEST, "Choose SMS or WhatsApp for your code.");
    }
}
