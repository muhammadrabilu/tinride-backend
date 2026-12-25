package com.tinride.admin;

import java.util.List;

/** Admin API bodies (docs/api/admin.md in the app repo). Lists are pages: {items, page, size, total}. */
public final class AdminDtos {

    private AdminDtos() {
    }

    public record Page<T>(List<T> items, int page, int size, long total) {
    }

    public record AdminDriver(
            String id, String name, String phoneNumber, String status, String statusReason, String signedUpAt,
            String dateOfBirth, String gender, String idNumber, String approvedAt,
            String vehicleType, String vehicleModel, String vehicleColor, String plateNumber,
            boolean online, long completedTrips, String profileImage,
            /** Unpaid commission, and whether they're flagged for it (and why). */
            long commissionOwed, boolean flagged, String flagReason,
            /** The driver deleted their account: no name or number; their trips and payments stay. */
            boolean deleted,
            /** The average of their last 100 ratings (null under 3), how many in all, and "low": under 4.0 with 10 or more. */
            Double rating, int ratingCount, boolean lowRating) {
    }

    /** The vehicle as checked at the office (PUT …/vehicle; optional on approve when already saved). */
    public record VehicleBody(String vehicleType, String vehicleModel, String vehicleColor, String plateNumber) {
        boolean isEmpty() {
            return vehicleType == null && vehicleModel == null && vehicleColor == null && plateNumber == null;
        }
    }

    public record ReasonBody(String reason) {
    }

    /** PUT admin/fares: any of the settings; one left out keeps its current value. */
    public record FaresUpdate(Long baseFare, Long perKm, Long perMinute, Long minimumFare, Double highDemandMultiplier,
                              Double carFactor, Double kekeFactor, Double motorcycleFactor, Double goAndComeMultiplier,
                              Double bookingFeePercent, Long waitingFeePerMinute, Double commissionPercent, Long commissionLimit) {

        public com.tinride.ride.FareRules over(com.tinride.ride.FareRules c) {
            return new com.tinride.ride.FareRules(
                    or(baseFare, c.baseFare()), or(perKm, c.perKm()), or(perMinute, c.perMinute()), or(minimumFare, c.minimumFare()),
                    or(highDemandMultiplier, c.highDemandMultiplier()), or(carFactor, c.carFactor()), or(kekeFactor, c.kekeFactor()),
                    or(motorcycleFactor, c.motorcycleFactor()), or(goAndComeMultiplier, c.goAndComeMultiplier()),
                    or(bookingFeePercent, c.bookingFeePercent()), or(waitingFeePerMinute, c.waitingFeePerMinute()),
                    or(commissionPercent, c.commissionPercent()), or(commissionLimit, c.commissionLimit()));
        }

        private static <T> T or(T value, T current) {
            return value != null ? value : current;
        }
    }

    /**
     * The fare settings and what they make of a typical trip ([exampleKm] km, [exampleMinutes] min, normal demand),
     * so HQ sees the effect before and after a change.
     */
    public record Fares(com.tinride.ride.FareRules rules, String updatedAt, String updatedBy,
                        double exampleKm, int exampleMinutes, java.util.Map<String, Long> exampleFares) {
    }
}
