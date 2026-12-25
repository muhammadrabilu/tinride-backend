package com.tinride.ride;

import com.tinride.rating.RatingService;
import com.tinride.rating.RatingSide;

import com.tinride.maps.GeoPoint;
import com.tinride.photo.PhotoStorage;
import com.tinride.user.DriverProfile;
import com.tinride.user.DriverProfileRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** Turns rides into what the passenger and driver apps read, with live ETAs from the driver's position. */
@Component
public class RideViews {

    /** City driving: straight-line km × 1.3 for roads, at 25 km/h. Real routes are only fetched at booking. */
    static final double ROAD_FACTOR = 1.3;
    static final double CITY_KMH = 25;
    /** A position older than this isn't shown or used. */
    static final Duration FRESH_POSITION = Duration.ofMinutes(2);

    private final DriverProfileRepository drivers;
    private final RideRepository rides;
    private final PhotoStorage photos;
    private final FareService fares;
    private final Clock clock;
    private final RatingService ratings;

    public RideViews(DriverProfileRepository drivers, RideRepository rides, PhotoStorage photos, FareService fares, Clock clock,
                     RatingService ratings) {
        this.ratings = ratings;
        this.drivers = drivers;
        this.rides = rides;
        this.photos = photos;
        this.fares = fares;
        this.clock = clock;
    }

    public static int etaMin(double straightKm) {
        return Math.max(1, (int) Math.ceil(straightKm * ROAD_FACTOR / CITY_KMH * 60));
    }

    /** The driver's position if recent enough to trust. */
    GeoPoint freshPosition(DriverProfile d, Instant now) {
        GeoPoint p = d == null ? null : d.position();
        return p != null && d.getLocationAt() != null && d.getLocationAt().plus(FRESH_POSITION).isAfter(now) ? p : null;
    }

    public RideDtos.RideView passenger(Ride r) {
        Instant now = clock.instant();
        RideDtos.RideDriverView driverView = null;
        Integer driverEta = null;
        RideDtos.LatLng driverLocation = null;
        if (r.getDriver() != null) {
            DriverProfile d = drivers.findById(r.getDriver().getId()).orElse(null);
            driverView = new RideDtos.RideDriverView(r.getDriver().getId().toString(), r.getDriver().getName(),
                    r.getDriver().getPhoneNumber(), r.getDriver().shownRating(),
                    (int) rides.countByDriverIdAndStatus(r.getDriver().getId(), RideStatus.COMPLETED),
                    d != null && d.isApproved(),
                    d == null ? null : d.getVehicleModel(), d == null ? null : d.getVehicleColor(), d == null ? null : d.getPlateNumber(),
                    photos.url(r.getDriver().getProfileImageKey()));
            GeoPoint pos = RideStatus.WITH_DRIVER.contains(r.getStatus()) ? freshPosition(d, now) : null;
            if (pos != null) {
                driverLocation = new RideDtos.LatLng(pos.lat(), pos.lng());
                if (r.getStatus() == RideStatus.ACCEPTED) driverEta = etaMin(pos.kmTo(r.getPickup().position()));
            }
        }
        return new RideDtos.RideView(r.getId().toString(), r.getStatus().name(), r.getPickup().dto(), r.getDropoff().dto(),
                r.getVehicle().name(), r.isGoAndCome(), r.getQuotedFare(), r.fareSoFar(now), km(r), minutes(r), r.getPin(),
                driverView, driverEta, r.getArrivedAt() == null ? null : r.getArrivedAt().toEpochMilli(),
                r.getWaitingFeePerMinute(), r.isDriverVerified(), r.getCancelReason(), r.getRoutePolyline(), driverLocation,
                r.isNoDriverFound(), ratings.mine(r.getId(), RatingSide.BY_PASSENGER), ratings.canRate(r, RatingSide.BY_PASSENGER));
    }

    public RideDtos.RideRequestView request(Ride r, DriverProfile driver) {
        Instant now = clock.instant();
        GeoPoint pos = freshPosition(driver, now);
        Double pickupKm = pos == null ? null : round1(pos.kmTo(r.getPickup().position()) * ROAD_FACTOR);
        long fare = r.getQuotedFare();
        long commission = fares.current().commission(fare);
        int expires = (int) Math.max(0, Duration.between(now, r.getOfferExpiresAt()).toSeconds());
        return new RideDtos.RideRequestView(r.getId().toString(), r.getPickup().dto(), pickupKm,
                pos == null ? null : etaMin(pos.kmTo(r.getPickup().position())), r.getDropoff().dto(), km(r), minutes(r),
                fare, commission, fare - commission, expires);
    }

    public RideDtos.DriverTripView trip(Ride r, DriverProfile driver) {
        Instant now = clock.instant();
        String status = switch (r.getStatus()) {
            case ACCEPTED -> "TO_PICKUP";
            case ARRIVED -> "ARRIVED";
            case IN_PROGRESS -> "IN_TRIP";
            default -> r.getStatus().name();
        };
        GeoPoint pos = freshPosition(driver, now);
        Integer eta = null;
        Double distance = null;
        Float progress = null;
        if (r.getStatus() == RideStatus.ACCEPTED && pos != null) {
            double km = pos.kmTo(r.getPickup().position());
            eta = etaMin(km);
            distance = round1(km * ROAD_FACTOR);
        } else if (r.getStatus() == RideStatus.ARRIVED) {
            eta = 0;
            distance = 0.0;
        } else if (r.getStatus() == RideStatus.IN_PROGRESS) {
            double total = r.getPickup().position().kmTo(r.getDropoff().position());
            double left = pos == null ? total : pos.kmTo(r.getDropoff().position());
            eta = pos == null ? minutes(r) : etaMin(left);
            distance = round1(left * ROAD_FACTOR);
            progress = total <= 0 ? 1f : (float) Math.max(0, Math.min(1, 1 - left / total));
        }
        var p = r.getPassenger();
        int passengerTrips = (int) rides.countByPassengerIdAndStatus(p.getId(), RideStatus.COMPLETED);
        return new RideDtos.DriverTripView(r.getId().toString(), status,
                new RideDtos.TripPassenger(p.getName(), p.shownRating(), passengerTrips, p.getPhoneNumber()),
                r.getPickup().dto(), r.getDropoff().dto(), r.fareSoFar(now), eta, distance, null, progress, r.getRoutePolyline(),
                ratings.mine(r.getId(), RatingSide.BY_DRIVER), ratings.canRate(r, RatingSide.BY_DRIVER));
    }

    static double km(Ride r) {
        return round1(r.getDistanceMeters() / 1000.0);
    }

    static int minutes(Ride r) {
        return Math.max(1, (int) Math.round(r.getDurationSeconds() / 60.0));
    }

    static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
