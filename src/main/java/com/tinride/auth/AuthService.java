package com.tinride.auth;

import com.tinride.common.ApiException;
import com.tinride.common.PhoneNumbers;
import com.tinride.photo.PhotoStorage;
import com.tinride.user.DriverProfile;
import com.tinride.user.DriverProfileRepository;
import com.tinride.user.ParkProfile;
import com.tinride.user.ParkProfileRepository;
import com.tinride.user.User;
import com.tinride.user.UserDto;
import com.tinride.user.UserRepository;
import com.tinride.user.UserRole;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Sign up, login by code, refresh and logout (docs/api/auth.md in the app repo). */
@Service
public class AuthService {

    private static final Set<String> GENDERS = Set.of("MALE", "FEMALE", "OTHER");

    private final UserRepository users;
    private final DriverProfileRepository drivers;
    private final ParkProfileRepository parks;
    private final org.springframework.context.ApplicationEventPublisher events;
    private final com.tinride.push.DeviceTokenRepository pushTokens;
    private final OtpService otp;
    private final TokenService tokens;
    private final AuthProperties properties;
    private final PhotoStorage photos;
    private final Clock clock;

    public AuthService(UserRepository users, DriverProfileRepository drivers, ParkProfileRepository parks,
                       org.springframework.context.ApplicationEventPublisher events, com.tinride.push.DeviceTokenRepository pushTokens, OtpService otp, TokenService tokens,
                       AuthProperties properties, PhotoStorage photos, Clock clock) {
        this.users = users;
        this.drivers = drivers;
        this.parks = parks;
        this.events = events;
        this.pushTokens = pushTokens;
        this.otp = otp;
        this.tokens = tokens;
        this.properties = properties;
        this.photos = photos;
        this.clock = clock;
    }

    /** Sends a code to an existing account, whatever its role: the apps open the home screen for the role it returns. */
    @Transactional
    public OtpService.Sent login(AuthRequests.Login request) {
        String phone = PhoneNumbers.normalize(request.phoneNumber());
        if (users.findByPhoneNumber(phone).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "There's no Tin Ride account for this number. Sign up first.");
        }
        return otp.send(phone, OtpChannel.from(request.channel()));
    }

    /**
     * Creates the account (unverified until the code is entered) and sends the first code. An unverified account with
     * the same number is filled in again, so a sign-up that was given up on doesn't block the number.
     */
    @Transactional
    public OtpService.Sent register(AuthRequests.Register request) {
        UserRole role = request.role() == null || request.role().isBlank() ? roleFromFields(request)
                : UserRole.from(request.role()).filter(r -> r != UserRole.ADMIN)
                        .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "Choose passenger, driver or park."));
        String phone = PhoneNumbers.normalize(request.phoneNumber());
        OtpChannel channel = OtpChannel.from(request.channel());

        User user = users.findByPhoneNumber(phone).orElse(null);
        if (user != null && user.isVerified()) {
            throw new ApiException(HttpStatus.CONFLICT, "This number already has a Tin Ride account. Log in instead.");
        }
        if (user != null && user.getRole() != role) {
            // A half-finished sign-up as another kind of account: start again as this one
            drivers.deleteById(user.getId());
            parks.deleteById(user.getId());
            users.delete(user);
            users.flush();
            user = null;
        }
        if (user == null) user = users.save(new User(phone, role));

        switch (role) {
            case PASSENGER -> fillPassenger(user, request);
            case DRIVER -> fillDriver(user, request);
            case PARK -> fillPark(user, request);
            default -> throw new IllegalStateException();
        }
        return otp.send(phone, channel);
    }

    /**
     * Checks the code and logs in: a new session for this device. Any session on another device ends, and its app is
     * told it logged in elsewhere. Wrong tries are kept even though this throws.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResponses.Tokens verify(AuthRequests.VerifyCode request) {
        String phone = PhoneNumbers.normalize(request.phoneNumber());
        otp.verify(phone, request.otp());
        User user = users.findByPhoneNumber(phone).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "There's no Tin Ride account for this number. Sign up first."));
        user.setVerified(true);

        // One phone per account: a login on another phone retires the old phone's tokens (refused at its next
        // refresh) and tells it at once by push. The same phone again changes nothing.
        String deviceId = request.deviceID() == null || request.deviceID().isBlank()
                ? "unknown-" + UUID.randomUUID() : request.deviceID().trim();
        String previous = user.getActiveDeviceId();
        if (previous != null && !previous.equals(deviceId)) {
            user.setTokenVersion(user.getTokenVersion() + 1);
            events.publishEvent(new AuthEvents.LoggedInElsewhere(user.getId(), previous));
        }
        user.setActiveDeviceId(deviceId);
        users.saveAndFlush(user);
        return new AuthResponses.Tokens(tokens.accessToken(user, deviceId), tokens.refreshToken(user, deviceId, clock.instant()),
                UserDto.of(user, photos.url(user.getProfileImageKey())));
    }

    /**
     * A new access token for a valid refresh token: signature, type and its 30 days (never extended), then the account
     * must still have this phone as its phone and the same token version. Refresh tokens don't rotate.
     */
    @Transactional(readOnly = true)
    public AuthResponses.Tokens refresh(AuthRequests.Refresh request) {
        Jwt jwt = tokens.readRefresh(request.token().trim());
        if (jwt == null) throw sessionEnded();
        User user = users.findById(UUID.fromString(jwt.getSubject())).orElseThrow(AuthService::sessionEnded);
        String device = jwt.getClaimAsString(TokenService.DEVICE_CLAIM);
        // Logged out (no phone now): just ended. Another phone logged in since: say so (x-session-replaced)
        if (user.getActiveDeviceId() == null) throw sessionEnded();
        if (device == null || !device.equals(user.getActiveDeviceId())) throw new SessionReplacedException();
        Number version = (Number) jwt.getClaims().get(TokenService.VERSION_CLAIM);
        if (version == null || version.intValue() != user.getTokenVersion()) throw sessionEnded();
        return new AuthResponses.Tokens(tokens.accessToken(user, device), null, null);
    }

    /**
     * Logout: the account's tokens stop refreshing (its access token expires within minutes) and this phone's push
     * token goes. Only the account's current phone can do this, so logging out an old phone touches nothing else.
     */
    @Transactional
    public void logout(UUID userId, String deviceId) {
        users.findById(userId).filter(u -> deviceId != null && deviceId.equals(u.getActiveDeviceId())).ifPresent(u -> {
            u.setTokenVersion(u.getTokenVersion() + 1);
            u.setActiveDeviceId(null);
        });
        pushTokens.deleteByUserIdAndDeviceId(userId, deviceId);
    }

    private void fillPassenger(User user, AuthRequests.Register r) {
        user.setName(required(r.name(), "Enter your full name."));
        user.setState(required(r.state(), "Choose your state."));
        user.setLocalGovernment(required(r.localGovernment(), "Enter your local government."));
    }

    private void fillDriver(User user, AuthRequests.Register r) {
        String first = required(r.firstName(), "Enter your first and last name.");
        String last = required(r.lastName(), "Enter your first and last name.");
        LocalDate dateOfBirth;
        try {
            dateOfBirth = LocalDate.parse(required(r.dateOfBirth(), "Choose your date of birth."));
        } catch (DateTimeParseException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Choose your date of birth.");
        }
        String gender = required(r.gender(), "Choose your gender.").toUpperCase();
        if (!GENDERS.contains(gender)) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose your gender.");

        user.setName(first + " " + last);
        DriverProfile profile = drivers.findById(user.getId()).orElseGet(() -> new DriverProfile(user));
        profile.setFirstName(first);
        profile.setLastName(last);
        profile.setDateOfBirth(dateOfBirth);
        profile.setGender(gender);
        drivers.save(profile);
    }

    private void fillPark(User user, AuthRequests.Register r) {
        String parkName = required(r.parkName(), "Enter your park's name.");
        user.setName(required(r.ownerName(), "Enter the owner or manager's name."));
        String address = required(r.address(), "Enter the park's address.");
        if (r.vehicles() == null || r.vehicles() < 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Enter how many vehicles you have.");
        }
        List<String> routes = r.routes() == null ? List.of()
                : r.routes().stream().filter(s -> s != null && !s.isBlank()).map(String::trim).toList();
        if (routes.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose the routes you run.");

        ParkProfile profile = parks.findById(user.getId()).orElseGet(() -> new ParkProfile(user));
        profile.setParkName(parkName);
        profile.setCity(r.city() == null ? null : r.city().trim());
        profile.setAddress(address);
        profile.setVehicles(r.vehicles());
        profile.getRoutes().clear();
        profile.getRoutes().addAll(routes);
        parks.save(profile);
    }

    /**
     * No role sent: passenger, unless the body is clearly a driver's or a park's. App builds before 23 Dec 2026 left the
     * role out of driver and park sign-ups (it was a default value their Json skipped), so this keeps them working.
     */
    private static UserRole roleFromFields(AuthRequests.Register r) {
        if (r.parkName() != null && !r.parkName().isBlank()) return UserRole.PARK;
        if (r.firstName() != null && !r.firstName().isBlank()) return UserRole.DRIVER;
        return UserRole.PASSENGER;
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, message);
        return value.trim();
    }

    private static ApiException sessionEnded() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Your session has ended. Log in again to continue.");
    }
}
