package com.tinride.ride;

import com.tinride.common.ApiException;
import com.tinride.maps.GeoPoint;
import com.tinride.maps.MapsClient;
import com.tinride.place.PlaceDto;
import com.tinride.place.PlaceService;
import com.tinride.user.DriverProfile;
import com.tinride.user.DriverProfileRepository;
import com.tinride.user.User;
import com.tinride.user.UserRepository;
import java.security.SecureRandom;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The passenger's side of a ride: fares, booking, following it, cancelling, checking the driver's card. */
@Service
public class RideService {

    /** A ride nobody accepts in this time is cancelled with a message. */
    public static final Duration SEARCH_TIMEOUT = Duration.ofMinutes(3);
    static final String NO_DRIVERS = "No drivers are free near you right now. Try again.";
    /** Drivers who polled within this are counted as available. */
    static final Duration SEEN_RECENTLY = Duration.ofSeconds(30);

    private final RideRepository rides;
    private final UserRepository users;
    private final DriverProfileRepository drivers;
    private final PlaceService places;
    private final RouteService routes;
    private final RideViews views;
    private final IdCards idCards;
    private final DriverPool pool;
    private final FareService fares;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public RideService(RideRepository rides, UserRepository users, DriverProfileRepository drivers, PlaceService places,
                       RouteService routes, RideViews views, IdCards idCards, DriverPool pool, FareService fares,
                       ApplicationEventPublisher events, Clock clock) {
        this.rides = rides;
        this.users = users;
        this.drivers = drivers;
        this.places = places;
        this.routes = routes;
        this.views = views;
        this.idCards = idCards;
        this.pool = pool;
        this.fares = fares;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public RideDtos.Estimate estimate(UUID userId, RideDtos.EstimateBody body) {
        Trip t = trip(userId, body.pickup(), body.dropoff());
        boolean highDemand = highDemand();
        FareRules rules = fares.current();
        List<RideDtos.Option> options = new ArrayList<>();
        for (Vehicle v : Vehicle.values()) {
            options.add(new RideDtos.Option(v.name(), fare(rules, t, v, body.isGoAndCome(), highDemand), pickupEta(v, t.pickup().position())));
        }
        return new RideDtos.Estimate(t.km(), t.minutes(), highDemand, options, t.route().polyline());
    }

    @Transactional
    public RideDtos.RideView book(UUID userId, RideDtos.BookBody body) {
        if (rides.findFirstByPassengerIdAndStatusInOrderByCreatedAtDesc(userId, RideStatus.ACTIVE).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "You already have a ride on the way. Open it from Home.");
        }
        Vehicle vehicle = Vehicle.from(body.vehicle());
        if (body.quotedFare() == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Check the price and book again.");
        Trip t = trip(userId, body.pickup(), body.dropoff());
        FareRules rules = fares.current();
        long fare = fare(rules, t, vehicle, body.isGoAndCome(), highDemand());
        if (fare != body.quotedFare()) {
            throw new ApiException(HttpStatus.CONFLICT, "The price has changed to " + naira(fare) + ". Check it and book again.");
        }
        User passenger = users.getReferenceById(userId);
        Ride ride = rides.save(new Ride(passenger, RidePlace.of(t.pickup()), RidePlace.of(t.dropoff()), vehicle, body.isGoAndCome(), fare,
                rules.waitingFeePerMinute(), t.route().distanceMeters(), t.route().durationSeconds(), t.route().polyline(),
                "%04d".formatted(random.nextInt(10_000)), clock.instant()));
        // Offered to the nearest driver as soon as this is saved, not at their next poll
        events.publishEvent(new RideEvents.NeedsDriver(ride.getId()));
        return views.passenger(ride);
    }

    @Transactional
    public RideDtos.RideView active(UUID userId) {
        return rides.findFirstByPassengerIdAndStatusInOrderByCreatedAtDesc(userId, RideStatus.ACTIVE)
                .map(this::expireIfUnanswered)
                .filter(r -> RideStatus.ACTIVE.contains(r.getStatus()))
                .map(views::passenger).orElse(null);
    }

    @Transactional
    public RideDtos.RideView get(UUID userId, UUID rideId) {
        return views.passenger(expireIfUnanswered(own(userId, rideId)));
    }

    @Transactional
    public RideDtos.RideView cancel(UUID userId, UUID rideId) {
        Ride r = expireIfUnanswered(own(userId, rideId));
        switch (r.getStatus()) {
            case SEARCHING, ACCEPTED, ARRIVED -> {
                if (r.getDriver() != null) events.publishEvent(new RideEvents.PassengerCancelled(r.getId(), r.getDriver().getId()));
                r.setStatus(RideStatus.CANCELLED);
                r.setCancelledAt(clock.instant());
                r.setCancelReason("You cancelled this ride.");
                r.clearOffer();
            }
            case IN_PROGRESS -> throw new ApiException(HttpStatus.CONFLICT,
                    "Your trip has started, so it can't be cancelled. Use SOS if you need help.");
            default -> throw new ApiException(HttpStatus.CONFLICT, "This ride has already ended.");
        }
        return views.passenger(r);
    }

    /** The QR on the driver's ID card, scanned before getting in (design 27). */
    @Transactional
    public RideDtos.DriverCheck verifyDriver(UUID userId, UUID rideId, String code) {
        Ride r = own(userId, rideId);
        if (r.getDriver() == null) {
            return new RideDtos.DriverCheck(false, "No driver has accepted this ride yet.");
        }
        String scanned = idCards.idNumberIn(code);
        String expected = drivers.findById(r.getDriver().getId()).map(DriverProfile::getIdNumber).orElse(null);
        if (scanned == null || !scanned.equals(expected)) {
            return new RideDtos.DriverCheck(false,
                    "This ID card isn't your driver's. Don't get in. Call Tin Ride if you need help.");
        }
        r.setDriverVerified(true);
        return new RideDtos.DriverCheck(true, "This is your driver, " + r.getDriver().getName() + ". Have a good trip.");
    }

    /** Waiting rides nobody can or did take: cancelled with a message (run every few seconds by RideSweeper). */
    @Transactional
    public int expireUnanswered() {
        List<Ride> waiting = rides.findByStatusAndSearchStartedAtBefore(RideStatus.SEARCHING, clock.instant());
        waiting.forEach(this::expireIfUnanswered);
        return (int) waiting.stream().filter(r -> r.getStatus() == RideStatus.CANCELLED).count();
    }

    /**
     * Cancels a waiting ride when no driver can take it: nobody offered it now and nobody left who could be (none
     * online with that vehicle, all on trips, or all skipped it), or nobody accepted within [SEARCH_TIMEOUT]. The
     * passenger's app then offers Try again. Run whenever the ride is read, so they hear within one poll.
     */
    Ride expireIfUnanswered(Ride r) {
        if (r.getStatus() != RideStatus.SEARCHING) return r;
        Instant now = clock.instant();
        boolean offeredNow = r.getOfferedTo() != null && r.getOfferExpiresAt().isAfter(now);
        boolean timedOut = r.getSearchStartedAt().plus(SEARCH_TIMEOUT).isBefore(now);
        if (timedOut || (!offeredNow && !pool.anyoneCouldTake(r))) {
            r.setStatus(RideStatus.CANCELLED);
            r.setCancelledAt(now);
            r.setCancelReason(NO_DRIVERS);
            r.setNoDriverFound(true);
            r.clearOffer();
            events.publishEvent(new RideEvents.NoDriverFound(r.getId()));
        }
        return r;
    }

    private Ride own(UUID userId, UUID rideId) {
        return rides.findById(rideId).filter(r -> r.getPassenger().getId().equals(userId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "We couldn't find this ride."));
    }

    private record Trip(PlaceDto pickup, PlaceDto dropoff, MapsClient.Route route) {
        double km() {
            return RideViews.round1(route.distanceMeters() / 1000.0);
        }

        int minutes() {
            return Math.max(1, (int) Math.round(route.durationSeconds() / 60.0));
        }
    }

    private Trip trip(UUID userId, PlaceDto pickupIn, PlaceDto dropoffIn) {
        PlaceDto pickup = places.resolve(userId, pickupIn, "pickup");
        PlaceDto dropoff = places.resolve(userId, dropoffIn, "drop-off");
        if (pickup.position().kmTo(dropoff.position()) < 0.05) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Your pickup and drop-off are the same place. Choose where you're going.");
        }
        return new Trip(pickup, dropoff, routes.route(pickup.position(), dropoff.position()));
    }

    private static long fare(FareRules rules, Trip t, Vehicle v, boolean goAndCome, boolean highDemand) {
        // Fares from the same rounded figures the passenger sees
        return rules.fare(t.km(), t.minutes(), v, goAndCome, highDemand);
    }

    /**
     * Busy: at least 3 rides waiting for a driver and more waiting than drivers free. Fares then go up 30%, as the spec
     * says, which the passenger sees before booking.
     */
    private boolean highDemand() {
        long waiting = rides.countByStatus(RideStatus.SEARCHING);
        long free = drivers.countByApprovedTrueAndOnlineTrueAndLastSeenAtAfter(clock.instant().minus(SEEN_RECENTLY));
        return waiting >= 3 && waiting > free;
    }

    /** Minutes for the nearest free driver of this type to reach the pickup, or null when none is online. */
    private Integer pickupEta(Vehicle v, GeoPoint pickup) {
        Instant now = clock.instant();
        return drivers.findByApprovedTrueAndOnlineTrueAndVehicleTypeAndLastSeenAtAfter(v, now.minus(SEEN_RECENTLY)).stream()
                .map(d -> views.freshPosition(d, now))
                .filter(p -> p != null)
                .map(p -> p.kmTo(pickup))
                .min(Comparator.naturalOrder())
                .map(RideViews::etaMin).orElse(null);
    }

    static String naira(long amount) {
        return "₦" + NumberFormat.getIntegerInstance(Locale.US).format(amount);
    }
}
