package com.tinride.ride;

import com.tinride.common.ApiException;
import com.tinride.maps.GeoPoint;
import com.tinride.user.DriverProfile;
import com.tinride.user.DriverProfileRepository;
import com.tinride.user.DriverStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The driver's side (docs/api/driver.md): online/offline, position, ride requests, and the trip to the end.
 *
 * Dispatch is pull-based: each online driver polls for a request every 5 s. A waiting ride is offered to one driver at
 * a time for [OFFER_TIME]: the nearest free driver of the right vehicle type (by reported position), then whoever has
 * waited longest since their last trip. Skipping, or letting the offer run out, passes it to the next driver.
 */
@Service
public class DispatchService {

    public static final Duration OFFER_TIME = Duration.ofSeconds(20);
    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final RideRepository rides;
    private final DriverProfileRepository drivers;
    private final RideService rideService;
    private final RideViews views;
    private final IdCards idCards;
    private final DriverPool pool;
    private final FareService fares;
    private final ApplicationEventPublisher events;
    private final com.tinride.commission.CommissionService commission;
    private final RideCancellationRepository cancellations;
    private final Clock clock;

    public DispatchService(RideRepository rides, DriverProfileRepository drivers, RideService rideService, RideViews views,
                           IdCards idCards, DriverPool pool, FareService fares, ApplicationEventPublisher events,
                           com.tinride.commission.CommissionService commission, RideCancellationRepository cancellations, Clock clock) {
        this.rides = rides;
        this.drivers = drivers;
        this.rideService = rideService;
        this.views = views;
        this.idCards = idCards;
        this.pool = pool;
        this.fares = fares;
        this.events = events;
        this.commission = commission;
        this.cancellations = cancellations;
        this.clock = clock;
    }

    // ---- Availability and position ----

    @Transactional
    public RideDtos.DriverSummary setOnline(UUID driverId, boolean online) {
        DriverProfile d = driver(driverId);
        Instant now = clock.instant();
        if (online) {
            switch (d.getStatus()) {
                case APPROVED -> { }
                case SUSPENDED -> throw new ApiException(HttpStatus.FORBIDDEN, "Your account is suspended"
                        + (d.getStatusReason() != null ? ": " + d.getStatusReason() : "") + ". Call Tin HQ to sort it out.");
                default -> throw new ApiException(HttpStatus.FORBIDDEN,
                        "Tin HQ hasn't approved your account yet. Visit the office to finish your registration.");
            }
            if (d.isCommissionFlagged()) throw new ApiException(HttpStatus.FORBIDDEN, commission.blockedMessage(d));
            if (!d.isOnline()) {
                d.setOnline(true);
                d.setOnlineSince(now);
                d.setLastSeenAt(now);
            }
        } else {
            goOffline(d, now);
        }
        return summary(d, now);
    }

    /** The driver deleted their account: offline at once, and an offer they hold goes to the next driver. */
    @Transactional
    public void takeOffline(UUID driverId) {
        drivers.findById(driverId).ifPresent(d -> goOffline(d, clock.instant()));
    }

    private void goOffline(DriverProfile d, Instant now) {
        if (!d.isOnline()) return;
        bankOnlineMinutes(d, now);
        d.setOnline(false);
        d.setOnlineSince(null);
        // An offer they're holding goes to the next driver
        rides.findByOfferedToAndOfferExpiresAtAfter(d.getUserId(), now).forEach(r -> pass(r, d.getUserId()));
    }

    /**
     * Flagged for unpaid commission: offline now, unless on a trip, which they finish (then [act] "complete" takes
     * them offline). Runs in the flagging transaction.
     */
    @org.springframework.context.event.EventListener
    public void flagged(com.tinride.commission.CommissionEvents.Flagged e) {
        drivers.findById(e.driverId()).ifPresent(d -> {
            if (!rides.existsByDriverIdAndStatusIn(d.getUserId(), RideStatus.WITH_DRIVER)) goOffline(d, clock.instant());
        });
    }

    @Transactional
    public void location(UUID driverId, RideDtos.LocationBody body) {
        if (body == null || body.lat() == null || body.lng() == null
                || Math.abs(body.lat()) > 90 || Math.abs(body.lng()) > 180) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "We couldn't read your location. Turn on location and try again.");
        }
        DriverProfile d = driver(driverId);
        d.setLat(body.lat());
        d.setLng(body.lng());
        d.setLocationAt(clock.instant());
    }

    // ---- Requests ----

    /** The ride offered to this driver now, or null. Also how the server knows the driver's app is still open. */
    @Transactional
    public RideDtos.RideRequestView next(UUID driverId) {
        Instant now = clock.instant();
        DriverProfile d = driver(driverId);
        d.setLastSeenAt(now);
        if (!d.isOnline() || d.getStatus() != DriverStatus.APPROVED || d.getVehicleType() == null) return null;
        if (rides.existsByDriverIdAndStatusIn(driverId, RideStatus.WITH_DRIVER)) return null;

        List<Ride> held = rides.findByOfferedToAndOfferExpiresAtAfter(driverId, now);
        for (Ride r : held) {
            if (r.getStatus() == RideStatus.SEARCHING) return views.request(r, d);
        }

        for (Ride r : rides.findByStatusAndVehicleOrderBySearchStartedAtAsc(RideStatus.SEARCHING, d.getVehicleType())) {
            rideService.expireIfUnanswered(r);
            if (r.getStatus() != RideStatus.SEARCHING) continue;
            if (r.getOfferedTo() != null && r.getOfferExpiresAt().isBefore(now)) pass(r, r.getOfferedTo());
            if (r.getOfferedTo() != null || r.getSkippedDrivers().contains(driverId)) continue;
            DriverProfile best = bestDriverFor(r, now);
            if (best != null && best.getUserId().equals(driverId)) {
                // Polling: the driver is looking at the app, so no push
                r.setOfferedTo(driverId);
                r.setOfferExpiresAt(now.plus(OFFER_TIME));
                return views.request(r, d);
            }
        }
        return null;
    }

    /**
     * Offers every waiting ride that has no live offer to its best driver, and pushes it to them: right after a
     * booking, a skip or a driver's cancel (RideEventHandlers), and every few seconds for offers that ran out
     * (RideSweeper). Polling (next) stays as the fallback for drivers without push.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int offerWaitingRides() {
        Instant now = clock.instant();
        int offered = 0;
        for (Vehicle v : Vehicle.values()) {
            for (Ride r : rides.findByStatusAndVehicleOrderBySearchStartedAtAsc(RideStatus.SEARCHING, v)) {
                if (r.getOfferedTo() != null && r.getOfferExpiresAt().isBefore(now)) pass(r, r.getOfferedTo());
                if (r.getOfferedTo() != null) continue;
                DriverProfile best = bestDriverFor(r, now);
                if (best == null) {
                    // Nobody left: cancelled now, with Try again for the passenger
                    rideService.expireIfUnanswered(r);
                    continue;
                }
                r.setOfferedTo(best.getUserId());
                r.setOfferExpiresAt(now.plus(OFFER_TIME));
                events.publishEvent(new RideEvents.Offered(r.getId(), best.getUserId()));
                offered++;
            }
        }
        return offered;
    }

    @Transactional
    public void accept(UUID driverId, UUID rideId) {
        Instant now = clock.instant();
        Ride r = rides.findById(rideId).orElseThrow(() -> gone());
        if (r.getStatus() != RideStatus.SEARCHING || !driverId.equals(r.getOfferedTo()) || r.getOfferExpiresAt().isBefore(now)) {
            throw gone();
        }
        if (rides.existsByDriverIdAndStatusIn(driverId, RideStatus.WITH_DRIVER)) {
            throw new ApiException(HttpStatus.CONFLICT, "Finish your current trip first.");
        }
        DriverProfile d = driver(driverId);
        r.setDriver(d.getUser());
        r.setStatus(RideStatus.ACCEPTED);
        r.setAcceptedAt(now);
        r.clearOffer();
        events.publishEvent(new RideEvents.Accepted(r.getId()));
    }

    @Transactional
    public void skip(UUID driverId, UUID rideId) {
        rides.findById(rideId).filter(r -> driverId.equals(r.getOfferedTo())).ifPresent(r -> {
            pass(r, driverId);
            events.publishEvent(new RideEvents.NeedsDriver(r.getId()));
        });
    }

    /** Moves the ride on from this driver: not offered to them again. */
    private void pass(Ride r, UUID driverId) {
        r.getSkippedDrivers().add(driverId);
        if (driverId.equals(r.getOfferedTo())) r.clearOffer();
    }

    private DriverProfile bestDriverFor(Ride r, Instant now) {
        GeoPoint pickup = r.getPickup().position();
        Comparator<DriverProfile> nearestFirst = Comparator.comparing(
                (DriverProfile d) -> {
                    GeoPoint p = views.freshPosition(d, now);
                    return p == null ? Double.MAX_VALUE : p.kmTo(pickup);
                });
        Comparator<DriverProfile> waitedLongest = Comparator.comparing(
                (DriverProfile d) -> d.getLastTripEndedAt() != null ? d.getLastTripEndedAt()
                        : d.getOnlineSince() != null ? d.getOnlineSince() : Instant.EPOCH);
        return pool.couldTake(r, now).stream()
                .filter(d -> rides.findByOfferedToAndOfferExpiresAtAfter(d.getUserId(), now).stream()
                        .noneMatch(o -> !o.getId().equals(r.getId()) && o.getStatus() == RideStatus.SEARCHING))
                .min(nearestFirst.thenComparing(waitedLongest))
                .orElse(null);
    }

    // ---- The trip ----

    @Transactional(readOnly = true)
    public RideDtos.DriverTripView trip(UUID driverId) {
        DriverProfile d = driver(driverId);
        return rides.findFirstByDriverIdAndStatusInOrderByCreatedAtDesc(driverId, RideStatus.WITH_DRIVER)
                .map(r -> views.trip(r, d)).orElse(null);
    }

    @Transactional
    public RideDtos.DriverTripView act(UUID driverId, UUID rideId, String action, String pin) {
        Instant now = clock.instant();
        DriverProfile d = driver(driverId);
        Ride r = rides.findById(rideId).filter(x -> x.getDriver() != null && x.getDriver().getId().equals(driverId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "We couldn't find this trip."));
        switch (action) {
            case "arrived" -> {
                require(r, RideStatus.ACCEPTED, "You can only arrive before the trip starts.");
                r.setStatus(RideStatus.ARRIVED);
                r.setArrivedAt(now);
                events.publishEvent(new RideEvents.DriverArrived(r.getId()));
            }
            case "start" -> {
                require(r, RideStatus.ARRIVED, "Tap \"I've arrived\" first, then start the trip.");
                if (pin == null || !pin.trim().equals(r.getPin())) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "That PIN isn't right. Ask the passenger for their 4-digit PIN.");
                }
                r.setStatus(RideStatus.IN_PROGRESS);
                r.setStartedAt(now);
            }
            case "complete" -> {
                require(r, RideStatus.IN_PROGRESS, "Start the trip before ending it.");
                long fare = r.fareSoFar(now);
                r.setFinalFare(fare);
                r.setCommission(fares.current().commission(fare));
                r.setStatus(RideStatus.COMPLETED);
                r.setCompletedAt(now);
                d.setLastTripEndedAt(now);
                events.publishEvent(new RideEvents.Completed(r.getId()));
                // This ride's commission may bring them to the limit; flagged (now or before), the trip was their last
                commission.afterRide(d);
                if (d.isCommissionFlagged()) goOffline(d, now);
            }
            case "cancel" -> {
                if (r.getStatus() != RideStatus.ACCEPTED && r.getStatus() != RideStatus.ARRIVED) {
                    throw new ApiException(HttpStatus.CONFLICT, "The trip has started, so it can't be cancelled. Use SOS if you need help.");
                }
                // The passenger isn't left stranded: the ride looks for another driver, not this one. Kept in this
                // driver's Trips as Cancelled (RideCancellation), whoever finishes it
                cancellations.save(new RideCancellation(r.getId(), driverId, now));
                r.setDriver(null);
                r.setStatus(RideStatus.SEARCHING);
                r.setAcceptedAt(null);
                r.setArrivedAt(null);
                r.setSearchStartedAt(now);
                r.getSkippedDrivers().add(driverId);
                d.setLastTripEndedAt(now);
                events.publishEvent(new RideEvents.DriverCancelled(r.getId()));
                events.publishEvent(new RideEvents.NeedsDriver(r.getId()));
                return new RideDtos.DriverTripView(r.getId().toString(), "CANCELLED", null, r.getPickup().dto(), r.getDropoff().dto(),
                        r.getQuotedFare(), null, null, null, null, null, null, false);
            }
            case "sos" -> {
                if (!RideStatus.WITH_DRIVER.contains(r.getStatus())) throw new ApiException(HttpStatus.CONFLICT, "This trip has ended.");
                r.setSos(true);
                org.slf4j.LoggerFactory.getLogger(DispatchService.class).warn(
                        "SOS on ride {} from driver {} at {},{}", r.getId(), driverId, d.getLat(), d.getLng());
            }
            default -> throw new ApiException(HttpStatus.NOT_FOUND, "This page doesn't exist.");
        }
        return views.trip(r, d);
    }

    private static void require(Ride r, RideStatus status, String message) {
        if (r.getStatus() != status) throw new ApiException(HttpStatus.CONFLICT, message);
    }

    // ---- Home, ID card, registration ----

    @Transactional(readOnly = true)
    public RideDtos.DriverSummary summary(UUID driverId) {
        return summary(driver(driverId), clock.instant());
    }

    private RideDtos.DriverSummary summary(DriverProfile d, Instant now) {
        Instant startOfDay = LocalDate.now(clock.withZone(LAGOS)).atStartOfDay(LAGOS).toInstant();
        List<Ride> today = rides.findByDriverIdAndStatusAndCompletedAtAfter(d.getUserId(), RideStatus.COMPLETED, startOfDay);
        long kept = today.stream().mapToLong(r -> r.getFinalFare() - r.getCommission()).sum();
        return new RideDtos.DriverSummary(d.isOnline(), kept, today.size(), onlineMinutesToday(d, now),
                commission.owed(d.getUserId()), commission.limit(), d.isCommissionFlagged(),
                d.isCommissionFlagged() ? commission.blockedMessage(d) : null);
    }

    private int onlineMinutesToday(DriverProfile d, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, LAGOS);
        int banked = today.equals(d.getOnlineMinutesDate()) ? d.getOnlineMinutesBanked() : 0;
        if (d.isOnline() && d.getOnlineSince() != null) {
            Instant from = d.getOnlineSince().isAfter(today.atStartOfDay(LAGOS).toInstant())
                    ? d.getOnlineSince() : today.atStartOfDay(LAGOS).toInstant();
            banked += (int) Duration.between(from, now).toMinutes();
        }
        return banked;
    }

    private void bankOnlineMinutes(DriverProfile d, Instant now) {
        d.setOnlineMinutesBanked(onlineMinutesToday(d, now));
        d.setOnlineMinutesDate(LocalDate.ofInstant(now, LAGOS));
    }

    @Transactional(readOnly = true)
    public RideDtos.DriverIdCard idCard(UUID driverId) {
        DriverProfile d = driver(driverId);
        boolean approved = d.getStatus() == DriverStatus.APPROVED && d.getIdNumber() != null;
        String validUntil = d.getApprovedAt() == null ? null
                : d.getApprovedAt().atZone(LAGOS).plusYears(1).format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH));
        return new RideDtos.DriverIdCard(d.getUser().getName(), approved ? d.getIdNumber() : "",
                d.getVehicleModel(), d.getVehicleType() == null ? null : d.getVehicleType().name(), d.getPlateNumber(),
                validUntil, approved, approved ? idCards.qr(d.getIdNumber()) : "");
    }

    /** Checks are done in person at the office; the app shows where the driver is. */
    @Transactional(readOnly = true)
    public RideDtos.DriverOnboarding onboarding(UUID driverId) {
        DriverProfile d = driver(driverId);
        boolean approved = d.getStatus() == DriverStatus.APPROVED;
        List<RideDtos.Document> bring = List.of(
                new RideDtos.Document("NIN slip or card", "Your National Identification Number"),
                new RideDtos.Document("Driver's licence", "Valid, not expired"),
                new RideDtos.Document("Vehicle papers", "Registration and roadworthiness"),
                new RideDtos.Document("Your vehicle", "Tin HQ checks it and notes the plate"));
        // Step 2 (the office visit, where identity checks happen) until Tin HQ approves; then all 6 done
        return new RideDtos.DriverOnboarding(approved, approved ? 6 : 2, null, bring, d.getStatus().name(), d.getStatusReason());
    }

    private DriverProfile driver(UUID driverId) {
        return drivers.findById(driverId).orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "This is for Tin Ride drivers."));
    }

    private static ApiException gone() {
        return new ApiException(HttpStatus.CONFLICT, "This request is no longer available.");
    }
}
