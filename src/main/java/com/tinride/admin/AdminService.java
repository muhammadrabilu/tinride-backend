package com.tinride.admin;

import com.tinride.common.ApiException;
import com.tinride.photo.PhotoStorage;
import com.tinride.ride.RideRepository;
import com.tinride.ride.RideStatus;
import com.tinride.ride.Vehicle;
import com.tinride.user.DriverProfile;
import com.tinride.user.DriverProfileRepository;
import com.tinride.user.DriverStatus;
import com.tinride.user.UserRepository;
import com.tinride.user.UserRole;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Tin HQ's work on drivers: approval after the in-person checks, rejection, suspension; and the overview numbers. */
@Service
public class AdminService {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final DriverProfileRepository drivers;
    private final UserRepository users;
    private final RideRepository rides;
    private final org.springframework.context.ApplicationEventPublisher events;
    private final PhotoStorage photos;
    private final com.tinride.ride.FareService fareService;
    private final com.tinride.ride.FareSettingsRepository fareSettings;
    private final com.tinride.commission.CommissionService commission;
    private final Clock clock;

    static final double LOW_RATING = 4.0;
    static final int LOW_RATING_MIN_COUNT = 10;

    public AdminService(DriverProfileRepository drivers, UserRepository users, RideRepository rides, org.springframework.context.ApplicationEventPublisher events,
                        PhotoStorage photos, com.tinride.ride.FareService fareService,
                        com.tinride.ride.FareSettingsRepository fareSettings, com.tinride.commission.CommissionService commission, Clock clock) {
        this.drivers = drivers;
        this.users = users;
        this.rides = rides;
        this.events = events;
        this.photos = photos;
        this.fareService = fareService;
        this.fareSettings = fareSettings;
        this.commission = commission;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AdminDtos.Page<AdminDtos.AdminDriver> drivers(String status, int page, int size) {
        int pageSize = Math.max(1, Math.min(size, 100));
        var request = PageRequest.of(Math.max(0, page), pageSize, Sort.by(Sort.Direction.DESC, "user.createdAt"));
        // "flagged": drivers stopped for unpaid commission, whatever their status
        var result = "flagged".equalsIgnoreCase(status == null ? null : status.trim())
                ? drivers.findByCommissionFlaggedTrue(request) : drivers.findByStatus(status(status), request);
        return new AdminDtos.Page<>(result.getContent().stream().map(this::view).toList(), result.getNumber(), pageSize, result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public AdminDtos.AdminDriver driver(UUID id) {
        return view(find(id));
    }

    /**
     * Records the vehicle Tin HQ checked at the office, at any point: before approval, or later when the driver
     * changes vehicle. Passengers see it when this driver accepts their ride.
     */
    @Transactional
    public AdminDtos.AdminDriver saveVehicle(UUID id, AdminDtos.VehicleBody body) {
        DriverProfile d = find(id);
        if (body == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Enter the vehicle details checked at the office.");
        Vehicle type = Vehicle.from(body.vehicleType());
        String model = required(body.vehicleModel(), "Enter the vehicle's make and model, e.g. Toyota Corolla.");
        String colour = required(body.vehicleColor(), "Enter the vehicle's colour.");
        // "plt 482  js" → "PLT 482 JS": one form, so the same plate can't be registered twice by spacing it differently
        String plate = required(body.plateNumber(), "Enter the plate number.").toUpperCase().replaceAll("\\s+", " ");
        drivers.findByPlateNumber(plate).filter(other -> !other.getUserId().equals(id)).ifPresent(other -> {
            throw new ApiException(HttpStatus.CONFLICT, "Another driver already has plate " + plate + ": "
                    + other.getUser().getName() + ". Check the plate.");
        });
        d.setVehicleType(type);
        d.setVehicleModel(model);
        d.setVehicleColor(colour);
        d.setPlateNumber(plate);
        return view(d);
    }

    /**
     * After the office visit: a Tin Ride ID number for the card. Also reinstates. Needs the vehicle: saved before
     * (Add vehicle) or sent with the approval.
     */
    @Transactional
    public AdminDtos.AdminDriver approve(UUID id, AdminDtos.VehicleBody body) {
        DriverProfile d = find(id);
        if (d.getStatus() == DriverStatus.APPROVED) throw new ApiException(HttpStatus.CONFLICT, "This driver is already approved.");
        if (body != null && !body.isEmpty()) saveVehicle(id, body);
        if (d.getVehicleType() == null || d.getPlateNumber() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Add the vehicle checked at the office before approving.");
        }
        d.setStatus(DriverStatus.APPROVED);
        d.setStatusReason(null);
        if (d.getIdNumber() == null) {
            d.setIdNumber("TR-JOS-%05d".formatted(drivers.highestIdNumber() + 1));
            d.setApprovedAt(clock.instant());
        }
        return view(d);
    }

    @Transactional
    public AdminDtos.AdminDriver reject(UUID id, AdminDtos.ReasonBody body) {
        DriverProfile d = find(id);
        if (d.getStatus() == DriverStatus.APPROVED) {
            throw new ApiException(HttpStatus.CONFLICT, "This driver is approved. Suspend them instead.");
        }
        stop(d, DriverStatus.REJECTED, reason(body, "Tell the driver why, e.g. the licence had expired."));
        return view(d);
    }

    @Transactional
    public AdminDtos.AdminDriver suspend(UUID id, AdminDtos.ReasonBody body) {
        DriverProfile d = find(id);
        if (d.getStatus() != DriverStatus.APPROVED) throw new ApiException(HttpStatus.CONFLICT, "Only approved drivers can be suspended.");
        if (rides.existsByDriverIdAndStatusIn(id, RideStatus.WITH_DRIVER)) {
            throw new ApiException(HttpStatus.CONFLICT, "This driver is on a trip. Suspend them when it ends.");
        }
        stop(d, DriverStatus.SUSPENDED, reason(body, "Tell the driver why they're suspended."));
        return view(d);
    }

    /** Off and logged out at once; they can log in again to read why, but can't go online. */
    private void stop(DriverProfile d, DriverStatus status, String reason) {
        Instant now = clock.instant();
        d.setStatus(status);
        d.setStatusReason(reason);
        d.setOnline(false);
        d.setOnlineSince(null);
        rides.findByOfferedToAndOfferExpiresAtAfter(d.getUserId(), now).forEach(r -> {
            r.getSkippedDrivers().add(d.getUserId());
            r.clearOffer();
        });
        // Their tokens stop refreshing (stateless: access tokens expire within minutes); the phone hears at once by push
        var user = d.getUser();
        user.setTokenVersion(user.getTokenVersion() + 1);
        events.publishEvent(new com.tinride.auth.AuthEvents.AccountStopped(user.getId()));
    }

    @Transactional(readOnly = true)
    public AdminDtos.Fares fares() {
        var saved = fareSettings.findById(com.tinride.ride.FareSettings.ID).orElse(null);
        com.tinride.ride.FareRules rules = fareService.current();
        Map<String, Long> examples = new LinkedHashMap<>();
        for (Vehicle v : Vehicle.values()) examples.put(v.name(), rules.fare(5, 15, v, false, false));
        return new AdminDtos.Fares(rules, saved == null || saved.getUpdatedAt() == null ? null : saved.getUpdatedAt().toString(),
                saved == null ? null : saved.getUpdatedBy(), 5, 15, examples);
    }

    @Transactional
    public AdminDtos.Fares updateFares(AdminDtos.FaresUpdate update, UUID adminId) {
        if (update == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Enter the fare settings.");
        com.tinride.ride.FareRules rules = update.over(fareService.current());
        String who = users.findById(adminId).map(u -> u.getName() != null ? u.getName() + " (" + u.getPhoneNumber() + ")" : u.getPhoneNumber())
                .orElse(null);
        fareService.update(rules, who);
        // A new commission limit flags (or clears) drivers at once
        commission.limitChanged();
        return fares();
    }

    /** The numbers on the admin home (flat, shown as cards). */
    @Transactional(readOnly = true)
    public Map<String, Long> overview() {
        Instant now = clock.instant();
        Instant startOfDay = LocalDate.now(clock.withZone(LAGOS)).atStartOfDay(LAGOS).toInstant();
        Map<String, Long> numbers = new LinkedHashMap<>();
        numbers.put("driversWaitingForApproval", drivers.findByStatus(DriverStatus.PENDING, PageRequest.of(0, 1)).getTotalElements());
        numbers.put("driversOnline", drivers.countByApprovedTrueAndOnlineTrueAndLastSeenAtAfter(now.minus(Duration.ofSeconds(30))));
        numbers.put("ridesToday", rides.countByCreatedAtAfter(startOfDay));
        numbers.put("ridesSearching", rides.countByStatus(RideStatus.SEARCHING));
        numbers.put("ridesUnderWay", rides.countByStatus(RideStatus.ACCEPTED) + rides.countByStatus(RideStatus.ARRIVED)
                + rides.countByStatus(RideStatus.IN_PROGRESS));
        numbers.put("passengers", users.countByRoleAndDeletedAtIsNull(UserRole.PASSENGER));
        numbers.put("paymentsToCheck", commission.pendingCount());
        numbers.put("driversFlagged", drivers.countByCommissionFlaggedTrue());
        numbers.put("driversLowRating", users.countByRoleAndRatingCountGreaterThanEqualAndRatingAverageLessThanAndDeletedAtIsNull(
                UserRole.DRIVER, LOW_RATING_MIN_COUNT, LOW_RATING));
        return numbers;
    }

    private DriverProfile find(UUID id) {
        return drivers.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "We couldn't find this driver."));
    }

    private AdminDtos.AdminDriver view(DriverProfile d) {
        var u = d.getUser();
        return new AdminDtos.AdminDriver(u.getId().toString(), u.shownName(), u.shownPhone(), d.getStatus().name(), d.getStatusReason(),
                u.getCreatedAt() == null ? null : u.getCreatedAt().toString(),
                d.getDateOfBirth() == null ? null : d.getDateOfBirth().toString(), d.getGender(), d.getIdNumber(),
                d.getApprovedAt() == null ? null : d.getApprovedAt().toString(),
                d.getVehicleType() == null ? null : d.getVehicleType().name(), d.getVehicleModel(), d.getVehicleColor(),
                d.getPlateNumber(), d.isOnline(), rides.countByDriverIdAndStatus(d.getUserId(), RideStatus.COMPLETED),
                photos.url(u.getProfileImageKey()), commission.owed(d.getUserId()), d.isCommissionFlagged(), d.getFlagReason(), u.isDeleted(),
                u.shownRating(), u.getRatingCount(), lowRating(u));
    }

    /** Under 4.0 over at least 10 ratings: enough to mean something. For HQ to look at; nothing happens automatically. */
    private static boolean lowRating(com.tinride.user.User u) {
        return u.getRatingCount() >= LOW_RATING_MIN_COUNT && u.getRatingAverage() != null && u.getRatingAverage() < LOW_RATING;
    }

    private static DriverStatus status(String value) {
        if (value == null || value.isBlank()) return DriverStatus.PENDING;
        for (DriverStatus s : DriverStatus.values()) if (s.name().equalsIgnoreCase(value.trim())) return s;
        throw new ApiException(HttpStatus.BAD_REQUEST, "Choose pending, approved, rejected, suspended or flagged.");
    }

    private static String reason(AdminDtos.ReasonBody body, String message) {
        return required(body == null ? null : body.reason(), message);
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, message);
        return value.trim();
    }
}
