package com.tinride.commission;

public final class Naira {

    private Naira() {
    }

    /** ₦5,200; −₦1,500 for a reversal. */
    public static String format(long amount) {
        return (amount < 0 ? "−₦" : "₦") + String.format("%,d", Math.abs(amount));
    }
}
