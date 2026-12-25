package com.tinride.ride;

import com.tinride.place.PlaceDto;
import java.util.List;

/** Trip history for the driver's Trips (37), the passenger's Activity (18), and a trip's details. */
public final class TripDtos {

    private TripDtos() {
    }

    /**
     * A row. [amount]: what the driver kept, or the fare the passenger paid; null for a cancelled ride ("—").
     * [person]: the passenger, shortened ("Ahmed D."), on the driver's list.
     */
    public record ActivityItem(String id, String title, long at, String vehicle, Double distanceKm, Long amount,
                               String status, String person) {
    }

    /** The driver's Trips: this week's numbers (Monday to now, after commission) and a page of trips. */
    public record DriverTrips(long weekKept, int weekTrips, double weekDistanceKm, Double rating,
                              List<ActivityItem> items, int page, boolean hasMore) {
    }

    /**
     * One trip. Times are epoch ms. [tripFare] is the booked fare, [waitingFee] what waiting added, [total] what
     * the passenger paid; [commission] and [kept] for the driver only. [person] is the other side: the driver (with
     * the vehicle) for passengers, the passenger for drivers.
     */
    public record TripDetails(String id, String status, PlaceDto pickup, PlaceDto dropoff, String vehicle, boolean goAndCome,
                              long requestedAt, Long startedAt, Long endedAt, Double distanceKm, Integer durationMin,
                              long tripFare, long waitingFee, Long total, Long commission, Long kept, String cancelReason,
                              String person, String vehicleDetails, String route,
                              /** What the caller gave (null until rated), and whether they still can (24 hours after the end). */
                              com.tinride.rating.RatingDtos.MyRating myRating, boolean canRate) {
    }
}
