package com.tinride.ride;

/**
 * The fare rules, as Tin HQ sets them in the admin app (FareSettings); [DEFAULTS] are the design spec's. Fare:
 * base + per km + per minute, at least the minimum; × high demand; × the vehicle's factor; × Go & Come; then the
 * booking fee. Rounded to the naira. Waiting is per whole minute after the driver arrives; commission is a share of
 * the final fare.
 */
public record FareRules(
        long baseFare,
        long perKm,
        long perMinute,
        long minimumFare,
        double highDemandMultiplier,
        double carFactor,
        double kekeFactor,
        double motorcycleFactor,
        double goAndComeMultiplier,
        double bookingFeePercent,
        long waitingFeePerMinute,
        double commissionPercent,
        /** Unpaid commission at which a driver is flagged. */
        long commissionLimit) {

    public static final FareRules DEFAULTS = new FareRules(350, 100, 15, 600, 1.3, 1.0, 0.7, 0.55, 2.0, 2.0, 25, 13.0, 5_000);

    public long fare(double distanceKm, double durationMin, Vehicle vehicle, boolean goAndCome, boolean highDemand) {
        double fare = Math.max(minimumFare, baseFare + perKm * distanceKm + perMinute * durationMin);
        if (highDemand) fare *= highDemandMultiplier;
        fare *= factor(vehicle);
        if (goAndCome) fare *= goAndComeMultiplier;
        fare *= 1 + bookingFeePercent / 100;
        return Math.round(fare);
    }

    public double factor(Vehicle vehicle) {
        return switch (vehicle) {
            case CAR -> carFactor;
            case KEKE -> kekeFactor;
            case MOTORCYCLE -> motorcycleFactor;
        };
    }

    /** Whole minutes waited, at [perMinute] naira. */
    public static long waitingFee(long waitedSeconds, long perMinute) {
        return Math.max(0, waitedSeconds / 60) * perMinute;
    }

    public long commission(long fare) {
        return Math.round(fare * commissionPercent / 100);
    }
}
