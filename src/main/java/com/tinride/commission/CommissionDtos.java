package com.tinride.commission;

import java.util.List;

/** Bodies for the driver's Earnings and Commission screens and the admin's Payments (docs/api/driver.md, admin.md). */
public final class CommissionDtos {

    private CommissionDtos() {
    }

    // ---- Driver ----

    public record DayKept(String label, long kept, boolean today) {
    }

    public record DriverEarnings(String label, long kept, long faresCollected, long commission, int jobs,
                                 List<DayKept> days, long commissionOwed, long commissionLimit, boolean flagged) {
    }

    public record CommissionLine(String title, long fare, long commission) {
    }

    public record ReceiptLine(String number, long amount, String method, String issuedAt, String url) {
    }

    /**
     * @param owed           unpaid commission now (never below 0; [credit] is what was paid ahead)
     * @param receiptPending a proof is waiting for Tin HQ
     * @param rejectedReason the last proof was rejected and nothing newer was sent: why
     */
    public record DriverCommission(long owed, long credit, long limit, boolean flagged, boolean flaggedManually, String flagReason,
                                   List<CommissionLine> recent, String bankName, String accountNumber, String accountName,
                                   boolean receiptPending, Long pendingAmount, String rejectedReason,
                                   List<ReceiptLine> receipts) {
    }

    // ---- Admin ----

    public record AmountBody(Long amount, String note) {
    }

    public record AdminPayment(String id, String driverId, String driverName, String driverPhone, String driverIdNumber,
                               String method, String status, Long claimedAmount, Long amount, long driverOwes,
                               String proofUrl, String proofType, String createdAt, String reviewedAt, String reviewedBy,
                               String rejectReason, String note, String receiptNumber, String receiptUrl, boolean reversed) {
    }

    public record FlagEntry(boolean flagged, String reason, String by, long owed, String at) {
    }

    /** A driver's commission for the admin: what they owe, the flag, payments and its history. */
    public record AdminDriverCommission(long owed, long credit, long limit, boolean flagged, boolean flaggedManually,
                                        String flagReason, String flaggedAt, List<AdminPayment> payments,
                                        List<FlagEntry> flagHistory) {
    }
}
