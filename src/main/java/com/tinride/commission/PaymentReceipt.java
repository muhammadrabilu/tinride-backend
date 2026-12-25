package com.tinride.commission;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * The record of an approved payment, for disputes: a copy of everything as it was at approval (names, amounts, what
 * was owed before and after, who approved), numbered in order (TR-PAY-000123). Never changed or deleted (@Immutable):
 * a mistake gets a reversal receipt of its own that points to this one.
 */
@Entity
@Immutable
@Table(name = "payment_receipts")
public class PaymentReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "payment_receipt_numbers")
    @SequenceGenerator(name = "payment_receipt_numbers", sequenceName = "payment_receipt_numbers", allocationSize = 1)
    private Long number;

    @Column(nullable = false)
    private UUID paymentId;
    @Column(nullable = false)
    private UUID driverId;
    private String driverName;
    private String driverPhone;
    private String driverIdNumber;

    @Column(nullable = false)
    private long amount;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentMethod method;
    @Column(nullable = false)
    private long owedBefore;
    @Column(nullable = false)
    private long owedAfter;
    private String approvedBy;
    @Column(nullable = false)
    private Instant issuedAt;
    /** For a reversal: the receipt it undoes. */
    private Long reverses;
    private String note;

    protected PaymentReceipt() {
    }

    public PaymentReceipt(UUID paymentId, UUID driverId, String driverName, String driverPhone, String driverIdNumber,
                          long amount, PaymentMethod method, long owedBefore, long owedAfter, String approvedBy,
                          Instant issuedAt, Long reverses, String note) {
        this.paymentId = paymentId;
        this.driverId = driverId;
        this.driverName = driverName;
        this.driverPhone = driverPhone;
        this.driverIdNumber = driverIdNumber;
        this.amount = amount;
        this.method = method;
        this.owedBefore = owedBefore;
        this.owedAfter = owedAfter;
        this.approvedBy = approvedBy;
        this.issuedAt = issuedAt;
        this.reverses = reverses;
        this.note = note;
    }

    /** TR-PAY-000123 */
    public static String label(long number) {
        return "TR-PAY-%06d".formatted(number);
    }

    public String label() { return label(number); }
    public Long getNumber() { return number; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getDriverId() { return driverId; }
    public String getDriverName() { return driverName; }
    public String getDriverPhone() { return driverPhone; }
    public String getDriverIdNumber() { return driverIdNumber; }
    public long getAmount() { return amount; }
    public PaymentMethod getMethod() { return method; }
    public long getOwedBefore() { return owedBefore; }
    public long getOwedAfter() { return owedAfter; }
    public String getApprovedBy() { return approvedBy; }
    public Instant getIssuedAt() { return issuedAt; }
    public Long getReverses() { return reverses; }
    public String getNote() { return note; }
}
