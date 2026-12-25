package com.tinride.auth.otp;

import com.tinride.auth.OtpChannel;
import java.util.Set;

/**
 * One company that delivers login codes (Sendchamp, the log in dev, later Termii or Twilio). It only delivers: the
 * code is made and checked by OtpService. Which provider sends what is decided in one place, [OtpRouter], from
 * tinride.otp.sms / tinride.otp.whatsapp; a provider knows nothing of the others.
 */
public interface OtpProvider {

    /** The name used in tinride.otp.sms / tinride.otp.whatsapp, e.g. "sendchamp". */
    String name();

    Set<OtpChannel> channels();

    /** Null when ready; otherwise the setting to fill in, e.g. "SENDCHAMP_API_KEY", for the start-up error. */
    default String missingSetting() {
        return null;
    }

    /** Sends [code] to [phoneNumber] (+2348031234567); throws [OtpDeliveryException] when it doesn't go. */
    DeliveryReceipt send(String phoneNumber, String code, OtpChannel channel);
}
