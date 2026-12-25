package com.tinride.commission;

public enum PaymentStatus {
    /** The driver uploaded proof; Tin HQ hasn't checked it yet. Doesn't lower what they owe. */
    PENDING,
    /** Checked and received by Tin HQ: lowers what they owe, and a receipt was issued. */
    APPROVED,
    /** Not received (wrong amount, unreadable, no money arrived); the reason is shown to the driver. */
    REJECTED
}
