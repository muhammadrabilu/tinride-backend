package com.tinride.commission;

import com.tinride.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * A commission payment: a driver's uploaded proof of a bank transfer (PENDING until Tin HQ checks it), or cash Tin HQ
 * recorded at the office, or a reversal of a mistaken approval. Only APPROVED payments lower what a driver owes, and
 * each approval issues a [PaymentReceipt].
 */
@Entity
@Table(name = "commission_payments", indexes = {
        @Index(name = "ix_commission_payments_driver", columnList = "driver_id"),
        @Index(name = "ix_commission_payments_status", columnList = "status")})
public class CommissionPayment {

    @Id
    @GeneratedValue
    private UUID id;

    @Version
    private long version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "driver_id")
    private User driver;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentMethod method;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    /** What the driver says they paid (null when they didn't say). */
    private Long claimedAmount;

    /** What Tin HQ received; negative for a reversal. Set when approved. */
    private Long amount;

    /** The driver's proof (bank receipt) in FileStore, and its type (image/jpeg, image/png, application/pdf). */
    private String proofKey;
    private String proofType;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant reviewedAt;
    private String reviewedBy;
    private String rejectReason;
    private String note;

    /** The receipt issued when approved. */
    private Long receiptNumber;

    protected CommissionPayment() {
    }

    public CommissionPayment(User driver, PaymentMethod method, PaymentStatus status, Instant createdAt) {
        this.driver = driver;
        this.method = method;
        this.status = status;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public User getDriver() { return driver; }
    public PaymentMethod getMethod() { return method; }
    public PaymentStatus getStatus() { return status; }
    public void setStatus(PaymentStatus status) { this.status = status; }
    public Long getClaimedAmount() { return claimedAmount; }
    public void setClaimedAmount(Long claimedAmount) { this.claimedAmount = claimedAmount; }
    public Long getAmount() { return amount; }
    public void setAmount(Long amount) { this.amount = amount; }
    public String getProofKey() { return proofKey; }
    public String getProofType() { return proofType; }
    public void setProof(String key, String type) { this.proofKey = key; this.proofType = type; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReviewedAt() { return reviewedAt; }
    public String getReviewedBy() { return reviewedBy; }
    public void reviewed(String by, Instant at) { this.reviewedBy = by; this.reviewedAt = at; }
    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public Long getReceiptNumber() { return receiptNumber; }
    public void setReceiptNumber(Long receiptNumber) { this.receiptNumber = receiptNumber; }
}
