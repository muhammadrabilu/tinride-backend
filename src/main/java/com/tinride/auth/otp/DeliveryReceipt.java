package com.tinride.auth.otp;

/** A code handed to a provider: [reference] is its id for the message, for tracing a "code never came". */
public record DeliveryReceipt(String provider, String reference) {
}
