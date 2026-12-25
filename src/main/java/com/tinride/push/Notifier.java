package com.tinride.push;

import com.tinride.ride.Ride;
import com.tinride.ride.RideEvents;
import com.tinride.ride.RideRepository;
import com.tinride.user.DriverProfileRepository;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The push notifications for rides, sent once the change is saved: the driver's request, and the passenger's trip
 * updates (only when their "Ride notifications" switch is on). Texts follow the app's voice: what happened, what to do.
 */
@Component
public class Notifier {

    private final RideRepository rides;
    private final DriverProfileRepository drivers;
    private final DeviceTokenRepository tokens;
    private final PushSender sender;
    private final PushProperties properties;
    private final TransactionTemplate tx;
    private final com.tinride.user.UserRepository users;

    public Notifier(RideRepository rides, DriverProfileRepository drivers, DeviceTokenRepository tokens, PushSender sender,
                    PushProperties properties, TransactionTemplate tx, com.tinride.user.UserRepository users) {
        this.users = users;
        this.rides = rides;
        this.drivers = drivers;
        this.tokens = tokens;
        this.sender = sender;
        this.properties = properties;
        this.tx = tx;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void offered(RideEvents.Offered e) {
        withRide(e.rideId(), r -> toDriver(e.driverId(), new PushMessage(
                "New ride request · " + naira(r.getQuotedFare()),
                r.getPickup().getName() + " → " + r.getDropoff().getName() + " · answer within 20 s",
                data("ride_request", r), true)));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void accepted(RideEvents.Accepted e) {
        withRide(e.rideId(), r -> {
            var d = drivers.findById(r.getDriver().getId()).orElse(null);
            // "in a silver Toyota Corolla (PLT 482 JS)": the colour in lower case, the model as HQ wrote it
            String car = "";
            if (d != null && d.getVehicleModel() != null) {
                String colour = d.getVehicleColor() == null ? "" : d.getVehicleColor().trim().toLowerCase(Locale.ENGLISH) + " ";
                car = " in a " + colour + d.getVehicleModel().trim() + (d.getPlateNumber() == null ? "" : " (" + d.getPlateNumber() + ")");
            }
            toPassenger(r, "Your driver is on the way", firstName(r.getDriver().getName()) + " is coming" + car + ".");
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void arrived(RideEvents.DriverArrived e) {
        withRide(e.rideId(), r -> toPassenger(r, "Your driver is here",
                "Waiting is " + naira(r.getWaitingFeePerMinute()) + " a minute from now. Your PIN is " + r.getPin() + "."));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void completed(RideEvents.Completed e) {
        withRide(e.rideId(), r -> toPassenger(r, "You've arrived",
                "Pay " + naira(r.getFinalFare() == null ? r.getQuotedFare() : r.getFinalFare()) + " in cash. Thanks for riding with Tin Ride."));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void noDriver(RideEvents.NoDriverFound e) {
        withRide(e.rideId(), r -> toPassenger(r, "No driver found", "No drivers are free right now. Tap to try again."));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void driverCancelled(RideEvents.DriverCancelled e) {
        withRide(e.rideId(), r -> toPassenger(r, "Your driver cancelled", "We're finding you another driver."));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void passengerCancelled(RideEvents.PassengerCancelled e) {
        withRide(e.rideId(), r -> toDriver(e.driverId(), new PushMessage("The passenger cancelled",
                "The trip to " + r.getDropoff().getName() + " was cancelled. You're free for the next request.",
                data("trip_cancelled", r), false)));
    }

    // ---- Commission (driver; a tap opens the Commission screen) ----

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void flagged(com.tinride.commission.CommissionEvents.Flagged e) {
        driverPush(e.driverId(), "You can't take rides for now",
                "You owe " + com.tinride.commission.Naira.format(e.owed()) + " in commission. Pay it and upload the receipt to drive again.");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void cleared(com.tinride.commission.CommissionEvents.Cleared e) {
        driverPush(e.driverId(), "You can go online again", "Your commission flag was cleared. Tap to go online.");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void paymentApproved(com.tinride.commission.CommissionEvents.PaymentApproved e) {
        driverPush(e.driverId(), "Payment received · " + com.tinride.commission.Naira.format(e.amount()),
                "Receipt " + e.receipt() + ". You now owe " + com.tinride.commission.Naira.format(e.owed()) + ".");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void paymentRejected(com.tinride.commission.CommissionEvents.PaymentRejected e) {
        driverPush(e.driverId(), "Tin HQ couldn't accept your receipt", e.reason() + " Tap to send it again.");
    }

    private void driverPush(java.util.UUID driverId, String title, String body) {
        tx.executeWithoutResult(s -> send(tokens.findLive(driverId), new PushMessage(title, body, Map.of("type", "commission"), false)));
    }

    // ---- The account's old phone (silent: the app logs out) ----

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void loggedInElsewhere(com.tinride.auth.AuthEvents.LoggedInElsewhere e) {
        tx.executeWithoutResult(s -> send(tokens.findByUserIdAndDeviceId(e.userId(), e.oldDeviceId()),
                new PushMessage("", "", Map.of("type", "logged_in_elsewhere"), false, true)));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void accountStopped(com.tinride.auth.AuthEvents.AccountStopped e) {
        tx.executeWithoutResult(s -> send(tokens.findLive(e.userId()),
                new PushMessage("", "", Map.of("type", "account_stopped"), false, true)));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void accountDeleted(com.tinride.auth.AuthEvents.AccountDeleted e) {
        PushMessage out = new PushMessage("", "", Map.of("type", "account_stopped"), false, true);
        e.pushTokens().forEach(token -> sender.send(token, out));
    }

    // ---- HQ ----

    /** Login codes stopped going through a provider (empty wallet, wrong key): every admin's phone hears at once. */
    @org.springframework.context.event.EventListener
    public void otpProviderNeedsAttention(com.tinride.auth.otp.OtpEvents.ProviderNeedsAttention e) {
        String why = e.kind() == com.tinride.auth.otp.OtpDeliveryException.Kind.OUT_OF_FUNDS
                ? "is out of funds. Top up the wallet." : "refused our settings. Check the API key and sender.";
        PushMessage message = new PushMessage("Login codes need attention", capitalize(e.provider()) + " " + why,
                Map.of("type", "otp_provider"), true);
        tx.executeWithoutResult(s -> users.findByRole(com.tinride.user.UserRole.ADMIN)
                .forEach(admin -> send(tokens.findLive(admin.getId()), message)));
    }

    private static String capitalize(String name) {
        return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    // ---- Sending ----

    private void withRide(UUID rideId, java.util.function.Consumer<Ride> send) {
        tx.executeWithoutResult(s -> rides.findById(rideId).ifPresent(send));
    }

    private void toPassenger(Ride r, String title, String body) {
        List<DeviceToken> live = tokens.findLive(r.getPassenger().getId()).stream().filter(DeviceToken::isRideUpdates).toList();
        send(live, new PushMessage(title, body, data("trip_update", r), false));
    }

    private void toDriver(UUID driverId, PushMessage message) {
        send(tokens.findLive(driverId), message);
    }

    private void send(List<DeviceToken> to, PushMessage m) {
        PushMessage out = m.silent() ? m : new PushMessage(properties.titlePrefix() + m.title(), m.body(), m.data(), m.urgent());
        for (DeviceToken t : to) {
            // An uninstalled app: stop trying that token
            if (sender.send(t.getToken(), out) == PushSender.Result.TOKEN_GONE) tokens.deleteByToken(t.getToken());
        }
    }

    private static Map<String, String> data(String type, Ride r) {
        return Map.of("type", type, "rideId", r.getId().toString());
    }

    private static String naira(long amount) {
        return "₦" + NumberFormat.getIntegerInstance(Locale.US).format(amount);
    }

    private static String firstName(String name) {
        return name == null || name.isBlank() ? "Your driver" : name.trim().split("\\s+")[0];
    }
}
