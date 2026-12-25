package com.tinride.ride;

import com.tinride.common.ApiException;
import com.tinride.user.DriverProfile;
import com.tinride.user.DriverProfileRepository;
import com.tinride.user.User;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Finished rides (completed or cancelled) as history lists and details, for drivers and passengers. */
@Service
public class TripHistoryService {

    public static final int PAGE_SIZE = 30;
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final EnumSet<RideStatus> ENDED = EnumSet.of(RideStatus.COMPLETED, RideStatus.CANCELLED);
    private static final String YOU_CANCELLED = "You cancelled this trip; it went to another driver.";

    private final RideRepository rides;
    private final RideCancellationRepository cancellations;
    private final DriverProfileRepository drivers;
    private final Clock clock;

    private final com.tinride.rating.RatingService ratings;
    private final com.tinride.user.UserRepository users;

    public TripHistoryService(RideRepository rides, RideCancellationRepository cancellations, DriverProfileRepository drivers, Clock clock,
                              com.tinride.rating.RatingService ratings, com.tinride.user.UserRepository users) {
        this.ratings = ratings;
        this.users = users;
        this.rides = rides;
        this.cancellations = cancellations;
        this.drivers = drivers;
        this.clock = clock;
    }

    // ---- Driver ----

    /** The driver's trips for [filter] (all, completed, cancelled), newest first, [PAGE_SIZE] a page. */
    @Transactional(readOnly = true)
    public TripDtos.DriverTrips driverTrips(UUID driverId, String filter, int page) {
        String f = filter == null ? "all" : filter.trim().toLowerCase();
        if (!List.of("all", "completed", "cancelled").contains(f)) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose all, completed or cancelled.");

        // Rides they drove (or that were cancelled while theirs), and rides they cancelled that went to someone else
        List<TripDtos.ActivityItem> all = new ArrayList<>();
        Map<UUID, Boolean> own = new HashMap<>();
        for (Ride r : rides.findByDriverIdAndStatusIn(driverId, ENDED)) {
            own.put(r.getId(), true);
            if (f.equals("all") || r.getStatus().name().equalsIgnoreCase(f)) all.add(driverItem(r, r.getStatus(), endedAt(r)));
        }
        if (!f.equals("completed")) {
            for (RideCancellation c : cancellations.findByDriverId(driverId)) {
                if (own.containsKey(c.getRideId())) continue;
                rides.findById(c.getRideId()).ifPresent(r -> all.add(driverItem(r, RideStatus.CANCELLED, c.getAt())));
            }
        }
        all.sort(Comparator.comparingLong(TripDtos.ActivityItem::at).reversed());
        int p = Math.max(0, page);
        int from = Math.min(all.size(), p * PAGE_SIZE);
        int to = Math.min(all.size(), from + PAGE_SIZE);

        Instant weekStart = LocalDate.now(clock.withZone(LAGOS)).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(LAGOS).toInstant();
        List<Ride> week = rides.findByDriverIdAndStatusAndCompletedAtAfter(driverId, RideStatus.COMPLETED, weekStart);
        long kept = week.stream().mapToLong(r -> r.getFinalFare() - r.getCommission()).sum();
        double km = round1(week.stream().mapToInt(Ride::getDistanceMeters).sum() / 1000.0);
        Double rating = users.findById(driverId).map(com.tinride.user.User::shownRating).orElse(null);
        return new TripDtos.DriverTrips(kept, week.size(), km, rating, all.subList(from, to), p, to < all.size());
    }

    @Transactional(readOnly = true)
    public TripDtos.TripDetails driverTrip(UUID driverId, UUID rideId) {
        Ride r = rides.findById(rideId).orElseThrow(TripHistoryService::notFound);
        boolean theirs = r.getDriver() != null && r.getDriver().getId().equals(driverId);
        if (theirs) return details(r, r.getStatus(), endedAt(r), true, r.getCancelReason(), passengerName(r.getPassenger()), null);
        // A ride they cancelled: shown as it was for them, not how it ended with another driver
        RideCancellation c = cancellations.findFirstByRideIdAndDriverIdOrderByAtDesc(rideId, driverId).orElseThrow(TripHistoryService::notFound);
        return details(r, RideStatus.CANCELLED, c.getAt(), true, YOU_CANCELLED, passengerName(r.getPassenger()), null);
    }

    private TripDtos.ActivityItem driverItem(Ride r, RideStatus status, Instant at) {
        Long amount = status == RideStatus.COMPLETED && r.getFinalFare() != null ? r.getFinalFare() - r.getCommission() : null;
        return new TripDtos.ActivityItem(r.getId().toString(), title(r), at.toEpochMilli(), r.getVehicle().name(), km(r), amount,
                status.name(), passengerName(r.getPassenger()));
    }

    // ---- Passenger ----

    /** The passenger's finished rides, newest first; the one under way is on top from /rides/active. */
    @Transactional(readOnly = true)
    public List<TripDtos.ActivityItem> passengerTrips(UUID passengerId, int page) {
        return rides.findByPassengerIdAndStatusInOrderByCreatedAtDesc(passengerId, ENDED, PageRequest.of(Math.max(0, page), PAGE_SIZE))
                .stream()
                .map(r -> new TripDtos.ActivityItem(r.getId().toString(), title(r), endedAt(r).toEpochMilli(), r.getVehicle().name(), km(r),
                        r.getStatus() == RideStatus.COMPLETED ? r.getFinalFare() : null, r.getStatus().name(), null))
                .toList();
    }

    @Transactional(readOnly = true)
    public TripDtos.TripDetails passengerTrip(UUID passengerId, UUID rideId) {
        Ride r = rides.findById(rideId).filter(x -> x.getPassenger().getId().equals(passengerId)).orElseThrow(TripHistoryService::notFound);
        String vehicle = null;
        String driver = null;
        if (r.getDriver() != null) {
            driver = r.getDriver().shownName();
            DriverProfile d = drivers.findById(r.getDriver().getId()).orElse(null);
            if (d != null) {
                vehicle = String.join(" · ", java.util.stream.Stream.of(d.getVehicleColor(), d.getVehicleModel(), d.getPlateNumber())
                        .filter(s -> s != null && !s.isBlank()).toList());
            }
        }
        return details(r, r.getStatus(), endedAt(r), false, r.getCancelReason(), driver, vehicle == null || vehicle.isBlank() ? null : vehicle);
    }

    // ---- Shared ----

    private TripDtos.TripDetails details(Ride r, RideStatus status, Instant ended, boolean forDriver, String cancelReason,
                                         String person, String vehicleDetails) {
        boolean done = status == RideStatus.COMPLETED;
        long total = done && r.getFinalFare() != null ? r.getFinalFare() : r.getQuotedFare();
        Integer minutes = done && r.getStartedAt() != null && r.getCompletedAt() != null
                ? (int) Math.max(1, Duration.between(r.getStartedAt(), r.getCompletedAt()).toMinutes())
                : (r.getDurationSeconds() > 0 ? Math.max(1, Math.round(r.getDurationSeconds() / 60f)) : null);
        return new TripDtos.TripDetails(r.getId().toString(), status.name(), r.getPickup().dto(), r.getDropoff().dto(), r.getVehicle().name(),
                r.isGoAndCome(), r.getCreatedAt().toEpochMilli(), done && r.getStartedAt() != null ? r.getStartedAt().toEpochMilli() : null,
                ended.toEpochMilli(), km(r), minutes, r.getQuotedFare(), done ? Math.max(0, total - r.getQuotedFare()) : 0,
                done ? total : null,
                forDriver && done ? r.getCommission() : null, forDriver && done ? total - r.getCommission() : null,
                done ? null : cancelReason, person, vehicleDetails, r.getRoutePolyline(),
                // [status] is the caller's: a ride a driver cancelled may have been completed (and rated) by another
                done ? ratings.mine(r.getId(), side(forDriver)) : null, done && ratings.canRate(r, side(forDriver)));
    }

    private static com.tinride.rating.RatingSide side(boolean forDriver) {
        return forDriver ? com.tinride.rating.RatingSide.BY_DRIVER : com.tinride.rating.RatingSide.BY_PASSENGER;
    }

    private static Instant endedAt(Ride r) {
        if (r.getCompletedAt() != null) return r.getCompletedAt();
        if (r.getCancelledAt() != null) return r.getCancelledAt();
        return r.getCreatedAt();
    }

    /** "Bauchi Road → Jos Main Market" (the app shortens it to fit). */
    private static String title(Ride r) {
        return name(r.getPickup()) + " → " + name(r.getDropoff());
    }

    private static String name(RidePlace p) {
        if (p == null) return "—";
        return p.getName() != null && !p.getName().isBlank() ? p.getName() : p.getAddress() != null ? p.getAddress() : "—";
    }

    private static Double km(Ride r) {
        return r.getDistanceMeters() > 0 ? round1(r.getDistanceMeters() / 1000.0) : null;
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    /** "Ahmed Danladi" → "Ahmed D.": enough for the driver to recognise the trip, no more. */
    static String shortName(String name) {
        if (name == null || name.isBlank()) return null;
        String[] parts = name.trim().split("\\s+");
        return parts.length == 1 ? parts[0] : parts[0] + " " + Character.toUpperCase(parts[parts.length - 1].charAt(0)) + ".";
    }

    private static String passengerName(User passenger) {
        return passenger == null ? null : passenger.isDeleted() ? passenger.shownName() : shortName(passenger.getName());
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "We couldn't find this trip.");
    }
}
