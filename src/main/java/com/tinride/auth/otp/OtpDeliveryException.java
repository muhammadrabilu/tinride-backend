package com.tinride.auth.otp;

/**
 * A provider couldn't deliver a code. Each provider turns its own errors into a [Kind], so [OtpRouter] decides what
 * to do next without knowing any provider's error codes.
 */
public class OtpDeliveryException extends RuntimeException {

    public enum Kind {
        /** A timeout, a 5xx, too many requests: another provider may manage. */
        RETRYABLE,
        /** The number was refused (or has no WhatsApp): no other provider of this channel will do better. */
        REJECTED,
        /** The provider's wallet is empty: HQ must top it up. */
        OUT_OF_FUNDS,
        /** A wrong API key or sender: HQ must fix the settings. */
        MISCONFIGURED,
    }

    private final Kind kind;

    public OtpDeliveryException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public OtpDeliveryException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
