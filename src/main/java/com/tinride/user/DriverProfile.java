package com.tinride.user;

import jakarta.persistence.Column;
import com.tinride.maps.GeoPoint;
import com.tinride.ride.Vehicle;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.Instant;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.DynamicUpdate;
import jakarta.persistence.Id;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A driver: what sign up (design 03) collects, Tin HQ's approval with the vehicle checked at the office, and their
 * live state (online, position) for dispatch. Only changed columns are written ([DynamicUpdate]), so a position
 * update and a request poll landing together don't undo each other.
 */
@Entity
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DriverProfile {

    @Id
    private UUID userId;

    @MapsId
    @OneToOne(optional = false)
    private User user;

    private String firstName;

    private String lastName;

    private LocalDate dateOfBirth;

    /** MALE, FEMALE or OTHER */
    @Column(length = 10)
    private String gender;

    /** Kept in step with [status] (the column predates it). */
    @Column(nullable = false)
    private boolean approved;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private DriverStatus status;

    /** Why Tin HQ rejected or suspended the driver; shown to them. */
    private String statusReason;

    /** The Tin Ride ID number on the card (TR-JOS-00001), given at approval. */
    @Column(unique = true, length = 20)
    private String idNumber;

    private Instant approvedAt;

    // The vehicle, as checked at the office
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Vehicle vehicleType;
    private String vehicleModel;
    private String vehicleColor;
    private String plateNumber;

    // Live state for dispatch. Required columns added to a table that already has rows need a database default
    // (ddl-auto update can't fill them otherwise), hence @ColumnDefault.
    /**
     * Unpaid commission reached the limit (CommissionService): no going online and no new rides until Tin HQ approves a
     * payment. Set by the system, or by hand ([flaggedManually]: then only Tin HQ clears it).
     */
    @ColumnDefault("false")
    private boolean commissionFlagged;
    @ColumnDefault("false")
    private boolean flaggedManually;
    private String flagReason;
    private Instant flaggedAt;

    @ColumnDefault("false")
    private boolean online;
    private Instant onlineSince;
    /** The last request poll: a driver who stopped polling (app closed) isn't offered rides. */
    private Instant lastSeenAt;
    private Double lat;
    private Double lng;
    private Instant locationAt;
    private Instant lastTripEndedAt;

    // Minutes online today, for the home screen: banked when going offline, plus the current stretch
    private LocalDate onlineMinutesDate;
    @ColumnDefault("0")
    private int onlineMinutesBanked;

    public DriverProfile(User user) {
        this.user = user;
        this.status = DriverStatus.PENDING;
    }

    /** Rows from before [status] existed read as PENDING (or APPROVED if they were). */
    public DriverStatus getStatus() {
        return status != null ? status : approved ? DriverStatus.APPROVED : DriverStatus.PENDING;
    }

    public void setStatus(DriverStatus status) {
        this.status = status;
        this.approved = status == DriverStatus.APPROVED;
    }

    public GeoPoint position() {
        return lat == null || lng == null ? null : new GeoPoint(lat, lng);
    }

    public boolean isCommissionFlagged() { return commissionFlagged; }
    public boolean isFlaggedManually() { return flaggedManually; }
    public String getFlagReason() { return flagReason; }
    public Instant getFlaggedAt() { return flaggedAt; }

    public void flag(boolean manually, String reason, Instant at) {
        this.commissionFlagged = true;
        this.flaggedManually = manually;
        this.flagReason = reason;
        this.flaggedAt = at;
    }

    public void clearFlag() {
        this.commissionFlagged = false;
        this.flaggedManually = false;
        this.flagReason = null;
        this.flaggedAt = null;
    }
}
