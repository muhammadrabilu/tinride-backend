package com.tinride.user;

import com.tinride.auth.AuthEvents;
import com.tinride.auth.OtpChannel;
import com.tinride.auth.OtpService;
import com.tinride.commission.CommissionPaymentRepository;
import com.tinride.commission.CommissionService;
import com.tinride.commission.PaymentStatus;
import com.tinride.common.ApiException;
import com.tinride.common.PhoneNumbers;
import com.tinride.photo.PhotoStorage;
import com.tinride.push.DeviceToken;
import com.tinride.push.DeviceTokenRepository;
import com.tinride.ride.DispatchService;
import com.tinride.ride.RideRepository;
import com.tinride.ride.RideStatus;
import java.text.NumberFormat;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deleting an account (the stores require it, in the app and on the web). Deletion is at once and erases only the
 * basic personal data: name, phone number, email, photo (and state and area). The number and email are then free to
 * sign up again as a new account. The account's row stays, anonymised, so its rides, driver or park profile and
 * commission receipts are kept as they are for safety, disputes and tax.
 */
@Service
public class AccountDeletionService {

    private final UserRepository users;
    private final OtpService otp;
    private final RideRepository rides;
    private final CommissionService commission;
    private final CommissionPaymentRepository payments;
    private final DispatchService dispatch;
    private final DeviceTokenRepository pushTokens;
    private final PhotoStorage photos;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public AccountDeletionService(UserRepository users, OtpService otp, RideRepository rides, CommissionService commission,
                                  CommissionPaymentRepository payments, DispatchService dispatch, DeviceTokenRepository pushTokens,
                                  PhotoStorage photos, ApplicationEventPublisher events, Clock clock) {
        this.users = users;
        this.otp = otp;
        this.rides = rides;
        this.commission = commission;
        this.payments = payments;
        this.dispatch = dispatch;
        this.pushTokens = pushTokens;
        this.photos = photos;
        this.events = events;
        this.clock = clock;
    }

    /** In the app: a code to confirm, after checking nothing stops the deletion (so no code is wasted). */
    @Transactional
    public OtpService.Sent sendCode(UUID userId, String channel) {
        User user = live(userId);
        checkCanDelete(user);
        return otp.send(user.getPhoneNumber(), OtpChannel.from(channel));
    }

    /** Wrong tries count even though this throws, as at login. */
    @Transactional(noRollbackFor = ApiException.class)
    public void delete(UUID userId, String code) {
        User user = live(userId);
        checkCanDelete(user);
        otp.verify(user.getPhoneNumber(), required(code));
        erase(user);
    }

    /** On the web page: by phone number. */
    @Transactional
    public OtpService.Sent sendCodeByPhone(String phoneNumber, String channel) {
        User user = byPhone(phoneNumber);
        checkCanDelete(user);
        return otp.send(user.getPhoneNumber(), OtpChannel.from(channel));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public void deleteByPhone(String phoneNumber, String code) {
        User user = byPhone(phoneNumber);
        checkCanDelete(user);
        otp.verify(user.getPhoneNumber(), required(code));
        erase(user);
    }

    private void checkCanDelete(User user) {
        if (user.getRole() == UserRole.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Admin accounts can't be deleted here. Ask another admin to remove it.");
        }
        UUID id = user.getId();
        if (rides.findFirstByPassengerIdAndStatusInOrderByCreatedAtDesc(id, RideStatus.ACTIVE).isPresent()
                || rides.existsByDriverIdAndStatusIn(id, RideStatus.ACTIVE)) {
            throw new ApiException(HttpStatus.CONFLICT, "You have a ride in progress. Finish or cancel it first, then delete your account.");
        }
        if (user.getRole() == UserRole.DRIVER) {
            if (payments.existsByDriverIdAndStatus(id, PaymentStatus.PENDING)) {
                throw new ApiException(HttpStatus.CONFLICT,
                        "Tin HQ is still checking your commission payment. Once it's approved, you can delete your account.");
            }
            long owed = commission.owed(id);
            if (owed > 0) {
                throw new ApiException(HttpStatus.CONFLICT, "You owe " + naira(owed)
                        + " in commission. Pay it on the Commission screen first, then delete your account.");
            }
        }
    }

    private void erase(User user) {
        UUID id = user.getId();
        String photo = user.getProfileImageKey();
        List<String> phones = pushTokens.findByUserId(id).stream().map(DeviceToken::getToken).toList();

        user.setName(null);
        user.setEmail(null);
        user.setAvatar(null);
        user.setProfileImageKey(null);
        user.setState(null);
        user.setLocalGovernment(null);
        // Frees the number for a new sign-up; fits the 20-character column and stays unique
        user.setPhoneNumber("deleted-" + id.toString().replace("-", "").substring(0, 12));
        user.setDeletedAt(clock.instant());
        // Refresh tokens stop working; the app logs out at once (and other phones by the push below)
        user.setTokenVersion(user.getTokenVersion() + 1);
        user.setActiveDeviceId(null);
        users.saveAndFlush(user);

        if (user.getRole() == UserRole.DRIVER) dispatch.takeOffline(id);
        pushTokens.deleteByUserId(id);
        photos.delete(photo);
        events.publishEvent(new AuthEvents.AccountDeleted(id, phones));
    }

    private User live(UUID userId) {
        return users.findById(userId).filter(u -> !u.isDeleted())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "This account no longer exists."));
    }

    private User byPhone(String phoneNumber) {
        return users.findByPhoneNumber(PhoneNumbers.normalize(phoneNumber)).filter(User::isVerified)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "There's no Tin Ride account for this number."));
    }

    private static String required(String code) {
        if (code == null || code.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "Enter the code we sent you.");
        return code;
    }

    private static String naira(long amount) {
        return "₦" + NumberFormat.getIntegerInstance(Locale.US).format(amount);
    }
}
