package com.tinride.auth.otp;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Who delivers login codes (tinride.otp.*): the one place to switch providers. Each list is tried in order.
 *
 * @param sms                     providers for SMS, e.g. "sendchamp,termii" (OTP_SMS)
 * @param whatsapp                providers for WhatsApp (OTP_WHATSAPP)
 * @param whatsappFallsBackToSms  when no WhatsApp provider delivers, send by SMS instead
 */
@ConfigurationProperties("tinride.otp")
public record OtpProperties(List<String> sms, List<String> whatsapp, boolean whatsappFallsBackToSms) {

    public OtpProperties {
        sms = clean(sms);
        whatsapp = clean(whatsapp);
    }

    private static List<String> clean(List<String> names) {
        return names == null ? List.of() : names.stream().map(String::trim).filter(n -> !n.isEmpty()).map(String::toLowerCase).toList();
    }
}
