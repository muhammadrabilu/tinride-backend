package com.tinride.auth.otp;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Sendchamp (tinride.otp.providers.sendchamp.*, from .env).
 *
 * @param apiKey          the live Public/Access key from the Sendchamp dashboard (SENDCHAMP_API_KEY)
 * @param baseUrl         https://api.sendchamp.com/api/v1
 * @param smsSender       an approved SMS sender ID, e.g. "TinRide"; empty: the account's default (SENDCHAMP_SMS_SENDER)
 * @param whatsappSender  our WhatsApp number once approved; empty: Sendchamp's shared number (SENDCHAMP_WHATSAPP_SENDER)
 */
@ConfigurationProperties("tinride.otp.providers.sendchamp")
public record SendchampProperties(String apiKey, String baseUrl, String smsSender, String whatsappSender) {

    public SendchampProperties {
        apiKey = blankToNull(apiKey);
        baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://api.sendchamp.com/api/v1" : baseUrl.trim();
        smsSender = blankToNull(smsSender);
        whatsappSender = blankToNull(whatsappSender);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
