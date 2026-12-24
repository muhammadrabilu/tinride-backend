package com.tinride.ride;

import com.tinride.common.ApiException;
import java.time.Clock;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The fare rules in force: Tin HQ's (admin app, Fares) or the spec's defaults until they change any. */
@Service
public class FareService {

    private final FareSettingsRepository settings;
    private final Clock clock;

    public FareService(FareSettingsRepository settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public FareRules current() {
        return settings.findById(FareSettings.ID).map(FareSettings::rules).orElse(FareRules.DEFAULTS);
    }

    /** New rules for new quotes from now on; rides already booked keep their price and waiting fee. */
    @Transactional
    public FareRules update(FareRules r, String adminPhone) {
        check(r);
        FareSettings s = settings.findById(FareSettings.ID).orElseGet(() -> FareSettings.of(FareRules.DEFAULTS));
        s.apply(r);
        s.setUpdatedAt(clock.instant());
        s.setUpdatedBy(adminPhone);
        settings.save(s);
        return s.rules();
    }

    private static void check(FareRules r) {
        if (r == null) throw bad("Enter the fare settings.");
        naira(r.baseFare(), 0, 100_000, "Base fare");
        naira(r.perKm(), 0, 10_000, "Price per km");
        naira(r.perMinute(), 0, 1_000, "Price per minute");
        naira(r.minimumFare(), 0, 100_000, "Minimum fare");
        times(r.highDemandMultiplier(), 1, 5, "High demand");
        times(r.carFactor(), 0.1, 5, "Car");
        times(r.kekeFactor(), 0.1, 5, "Keke");
        times(r.motorcycleFactor(), 0.1, 5, "Motorcycle");
        times(r.goAndComeMultiplier(), 1, 5, "Go & Come");
        percent(r.bookingFeePercent(), 0, 30, "Booking fee");
        naira(r.waitingFeePerMinute(), 0, 1_000, "Waiting fee per minute");
        percent(r.commissionPercent(), 0, 50, "Commission");
        naira(r.commissionLimit(), 0, 1_000_000, "Commission limit");
    }

    private static void naira(long v, long min, long max, String name) {
        if (v < min || v > max) throw bad(name + " must be between ₦" + min + " and ₦" + String.format("%,d", max) + ".");
    }

    private static void times(double v, double min, double max, String name) {
        if (Double.isNaN(v) || v < min || v > max) throw bad(name + " must be between × " + min + " and × " + max + ".");
    }

    private static void percent(double v, double min, double max, String name) {
        if (Double.isNaN(v) || v < min || v > max) throw bad(name + " must be between " + (int) min + "% and " + (int) max + "%.");
    }

    private static ApiException bad(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }
}
