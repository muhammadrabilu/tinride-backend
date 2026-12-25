package com.tinride.auth.otp;

/** Login codes that can't go out until HQ acts. */
public final class OtpEvents {

    private OtpEvents() {
    }

    /** [provider] refused for a reason only HQ can fix: an empty wallet or wrong settings. */
    public record ProviderNeedsAttention(String provider, OtpDeliveryException.Kind kind) {
    }
}
