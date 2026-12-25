package com.tinride.commission;

import java.util.UUID;

/** For pushes to the driver (push/Notifier), after the change is saved. */
public final class CommissionEvents {

    private CommissionEvents() {
    }

    public record Flagged(UUID driverId, long owed) {
    }

    public record Cleared(UUID driverId) {
    }

    public record PaymentApproved(UUID driverId, long amount, String receipt, long owed) {
    }

    public record PaymentRejected(UUID driverId, String reason) {
    }
}
