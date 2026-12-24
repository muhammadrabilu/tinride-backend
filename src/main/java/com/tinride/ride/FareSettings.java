package com.tinride.ride;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The fare rules Tin HQ sets in the admin app: one row (id 1). Missing: the spec's defaults (FareRules.DEFAULTS). */
@Entity
@Table(name = "fare_settings")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FareSettings {

    public static final int ID = 1;

    @Id
    private int id = ID;

    private long baseFare;
    private long perKm;
    private long perMinute;
    private long minimumFare;
    private double highDemandMultiplier;
    private double carFactor;
    private double kekeFactor;
    private double motorcycleFactor;
    private double goAndComeMultiplier;
    private double bookingFeePercent;
    private long waitingFeePerMinute;
    private double commissionPercent;
    private long commissionLimit;

    private Instant updatedAt;
    /** The admin who last changed them. */
    private String updatedBy;

    public static FareSettings of(FareRules r) {
        FareSettings s = new FareSettings();
        s.apply(r);
        return s;
    }

    public void apply(FareRules r) {
        baseFare = r.baseFare();
        perKm = r.perKm();
        perMinute = r.perMinute();
        minimumFare = r.minimumFare();
        highDemandMultiplier = r.highDemandMultiplier();
        carFactor = r.carFactor();
        kekeFactor = r.kekeFactor();
        motorcycleFactor = r.motorcycleFactor();
        goAndComeMultiplier = r.goAndComeMultiplier();
        bookingFeePercent = r.bookingFeePercent();
        waitingFeePerMinute = r.waitingFeePerMinute();
        commissionPercent = r.commissionPercent();
        commissionLimit = r.commissionLimit();
    }

    public FareRules rules() {
        return new FareRules(baseFare, perKm, perMinute, minimumFare, highDemandMultiplier, carFactor, kekeFactor,
                motorcycleFactor, goAndComeMultiplier, bookingFeePercent, waitingFeePerMinute, commissionPercent, commissionLimit);
    }
}
