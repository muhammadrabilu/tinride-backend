package com.tinride.ride;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tinride.place.PlaceDto;
import java.util.List;

/** Request and response bodies for rides and drivers (docs/api/rides.md, docs/api/driver.md in the app repo). */
public final class RideDtos {

    private RideDtos() {
    }

    // ---- Requests ----

    /** [goAndCome] left out means a one-way trip. */
    public record EstimateBody(PlaceDto pickup, PlaceDto dropoff, Boolean goAndCome) {
        public boolean isGoAndCome() {
            return Boolean.TRUE.equals(goAndCome);
        }
    }

    /** [quotedFare]: the fare the passenger saw; a different price now is a 409. */
    public record BookBody(PlaceDto pickup, PlaceDto dropoff, String vehicle, Boolean goAndCome, Long quotedFare) {
        public boolean isGoAndCome() {
            return Boolean.TRUE.equals(goAndCome);
        }
    }

    public record CodeBody(String code) {
    }

    public record PinBody(String pin) {
    }

    public record AvailabilityBody(Boolean online) {
    }

    public record LocationBody(Double lat, Double lng) {
    }

    // ---- Passenger ----

    public record LatLng(double lat, double lng) {
    }

    /** [route]: the encoded road polyline, for the Book map. */
    public record Estimate(double distanceKm, int durationMin, boolean highDemand, List<Option> options, String route) {
    }

    public record Option(String vehicle, long fare, Integer pickupEtaMin) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RideView(
            String id, String status, PlaceDto pickup, PlaceDto dropoff, String vehicle, boolean goAndCome,
            long fare, long fareSoFar, double distanceKm, int durationMin, String pin, RideDriverView driver,
            Integer driverEtaMin, Long arrivedAt, long waitingFeePerMin, boolean driverVerified, String cancelReason,
            /** The road route, for the maps. */
            String route,
            /** The driver's last reported position while they're on the ride. */
            LatLng driverLocation,
            /** Cancelled because no driver could take it: the app offers Try again. */
            boolean noDriverFound,
            /** After the trip: what the passenger gave (null until rated), and whether they still can (24 hours). */
            com.tinride.rating.RatingDtos.MyRating myRating,
            boolean canRate) {
    }

    public record RideDriverView(String id, String name, String phoneNumber, Double rating, int trips, boolean ninVerified,
                                 String vehicleModel, String vehicleColor, String plateNumber, String profileImage) {
    }

    public record DriverCheck(boolean valid, String message) {
    }

    // ---- Driver ----

    public record RideRequestView(String id, PlaceDto pickup, Double pickupDistanceKm, Integer pickupEtaMin, PlaceDto dropoff,
                                  double tripDistanceKm, int tripDurationMin, long fare, long commission, long driverKeeps,
                                  int expiresInSec) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DriverTripView(String id, String status, TripPassenger passenger, PlaceDto pickup, PlaceDto dropoff, long fare,
                                 Integer etaMin, Double distanceKm, Object instruction, Float progress, String route,
                                 /** After the trip: what the driver gave the passenger, and whether they still can. */
                                 com.tinride.rating.RatingDtos.MyRating myRating, Boolean canRate) {
    }

    public record TripPassenger(String name, Double rating, int trips, String phone) {
    }

    /** [flagged]: unpaid commission reached the limit; [flagMessage] says what to do (shown instead of Go online). */
    public record DriverSummary(boolean online, long todayEarnings, int todayTrips, int onlineMinutes, long commissionOwed,
                                long commissionLimit, boolean flagged, String flagMessage) {
    }

    public record DriverIdCard(String name, String idNumber, String vehicle, String vehicleType, String plate, String validUntil,
                               boolean approved, String qr) {
    }

    /** Steps 1 Apply · 2 Office visit · 3 Identity and documents · 4 Vehicle · 5 Training · 6 Approved (checks in person). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DriverOnboarding(boolean approved, int step, Object appointment, List<Document> documents, String status,
                                   String statusReason) {
    }

    public record Document(String name, String note) {
    }
}
