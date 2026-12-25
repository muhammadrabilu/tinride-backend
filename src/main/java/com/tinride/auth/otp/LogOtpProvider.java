package com.tinride.auth.otp;

import com.tinride.auth.OtpChannel;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * "log": writes the code to the server log instead of sending it, for dev and staging (which use the fixed code
 * anyway). Anyone who can read the log could log in as anyone, so [OtpRouter] refuses it in prod.
 */
@Component
public class LogOtpProvider implements OtpProvider {

    private static final Logger log = LoggerFactory.getLogger(LogOtpProvider.class);

    @Override
    public String name() {
        return "log";
    }

    @Override
    public Set<OtpChannel> channels() {
        return Set.of(OtpChannel.SMS, OtpChannel.WHATSAPP);
    }

    @Override
    public DeliveryReceipt send(String phoneNumber, String code, OtpChannel channel) {
        log.info("Login code for {} (by {}): {}", phoneNumber, channel.label(), code);
        return new DeliveryReceipt(name(), "log");
    }
}
