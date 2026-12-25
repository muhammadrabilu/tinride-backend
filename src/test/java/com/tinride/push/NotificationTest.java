package com.tinride.push;

import static org.assertj.core.api.Assertions.assertThat;

import com.tinride.TestSupport;
import com.tinride.ride.DispatchService;
import com.tinride.ride.RideRepository;
import com.tinride.ride.RideStatus;
import com.tinride.user.DriverProfileRepository;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Who gets which push, and when (docs/api/notifications.md in the app repo). */
@SpringBootTest(properties = {
        "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123",
        "tinride.auth.admin-phone=0909 222 0001",
        "tinride.auth.codes-per-hour=1000",
        "tinride.rides.sweep-ms=3600000",
        "tinride.rides.offer-ms=3600000",
})
@AutoConfigureMockMvc
@Import(TestSupport.class)
@ActiveProfiles("test")
class NotificationTest {

    private static final AtomicInteger NEXT = new AtomicInteger(3000);
    private static final Map<String, Object> MARKET = Map.of("id", "gp_market", "name", "Jos Main Market");
    private static final Map<String, Object> TERMINUS = Map.of("id", "gp_terminus", "name", "Terminus");

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired TestSupport.CapturedCodes codes;
    @Autowired TestSupport.TestClock clock;
    @Autowired TestSupport.FakePush push;
    @Autowired RideRepository rides;
    @Autowired DriverProfileRepository drivers;
    @Autowired DispatchService dispatch;
    @Autowired TransactionTemplate tx;
    private String adminToken;

    @BeforeEach
    void clean() {
        tx.executeWithoutResult(s -> {
            rides.findAll().stream().filter(r -> RideStatus.ACTIVE.contains(r.getStatus())).forEach(r -> {
                r.setStatus(RideStatus.CANCELLED);
                r.clearOffer();
            });
            drivers.findAll().forEach(d -> d.setOnline(false));
        });
        clock.advance(Duration.ofMinutes(5));
        push.sent.clear();
        adminToken = null;
    }

    private JsonNode call(RequestBuilder b) throws Exception {
        return json.readTree(mvc.perform(b).andReturn().getResponse().getContentAsString());
    }

    private JsonNode post(String path, Object body, String token) throws Exception {
        var b = MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body == null ? Map.of() : body));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return call(b);
    }

    private JsonNode get(String path, String token) throws Exception {
        return call(MockMvcRequestBuilders.get(path).header("Authorization", "Bearer " + token));
    }

    private String verify(String phone) throws Exception {
        return post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "d-" + phone), null)
                .get("data").get("token").asString();
    }

    private String phone() {
        return "+234907000" + NEXT.getAndIncrement();
    }

    record Account(String id, String token, String push) {
    }

    /** Registers this phone's push token, as the app does after login. */
    private void registerPush(String token, String pushToken, boolean rideUpdates) throws Exception {
        assertThat(post("/devices", Map.of("token", pushToken, "platform", "android", "rideUpdates", rideUpdates), token)
                .get("status").asInt()).isEqualTo(200);
    }

    private Account passenger(boolean rideUpdates) throws Exception {
        String p = phone();
        post("/auth/register", Map.of("name", "Amina Musa", "phoneNumber", p, "state", "Plateau", "localGovernment", "Jos North"), null);
        String token = verify(p);
        String pushToken = "push-" + p;
        registerPush(token, pushToken, rideUpdates);
        return new Account(null, token, pushToken);
    }

    private Account driver(double lat, double lng) throws Exception {
        String p = phone();
        post("/auth/register", Map.of("role", "driver", "firstName", "Ibrahim", "lastName", "Yakubu",
                "dateOfBirth", "1990-05-14", "gender", "MALE", "phoneNumber", p), null);
        JsonNode v = post("/auth/validate-otp", Map.of("phoneNumber", p, "otp", codes.lastFor(p), "deviceID", "dr"), null).get("data");
        String id = v.get("user").get("id").asString();
        String token = v.get("token").asString();
        if (adminToken == null) {
            post("/auth/login", Map.of("phoneNumber", "+2349092220001"), null);
            adminToken = verify("+2349092220001");
        }
        post("/admin/drivers/" + id + "/approve", Map.of("vehicleType", "CAR", "vehicleModel", "Toyota Corolla",
                "vehicleColor", "Silver", "plateNumber", "PLT " + NEXT.getAndIncrement() + " JS"), adminToken);
        post("/driver/availability", Map.of("online", true), token);
        post("/driver/location", Map.of("lat", lat, "lng", lng), token);
        String pushToken = "push-" + p;
        registerPush(token, pushToken, true);
        return new Account(id, token, pushToken);
    }

    private String book(String token) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("pickup", TERMINUS, "dropoff", MARKET, "vehicle", "CAR", "goAndCome", false));
        body.put("quotedFare", 1102);
        return post("/rides", body, token).get("data").get("id").asString();
    }

    @Test
    void theNearestDriverHearsAtOnceAndThePassengerFollowsTheTrip() throws Exception {
        Account far = driver(9.80, 8.85);
        Account near = driver(9.9231, 8.8891);
        Account passenger = passenger(true);
        String rideId = book(passenger.token());

        // Offered at booking, with a push, before any poll
        assertThat(push.to(near.push())).hasSize(1);
        PushMessage request = push.to(near.push()).getFirst();
        assertThat(request.title()).isEqualTo("New ride request · ₦1,102");
        assertThat(request.body()).isEqualTo("Terminus → Jos Main Market · answer within 20 s");
        assertThat(request.urgent()).isTrue();
        assertThat(request.data()).containsEntry("type", "ride_request").containsEntry("rideId", rideId);
        assertThat(push.to(far.push())).isEmpty();

        post("/driver/requests/" + rideId + "/accept", null, near.token());
        PushMessage accepted = push.to(passenger.push()).getLast();
        assertThat(accepted.title()).isEqualTo("Your driver is on the way");
        assertThat(accepted.body()).matches("Ibrahim is coming in a silver Toyota Corolla \\(PLT \\d+ JS\\)\\.");
        assertThat(accepted.urgent()).isFalse();

        post("/driver/trip/" + rideId + "/arrived", null, near.token());
        String pin = get("/rides/" + rideId, passenger.token()).get("data").get("pin").asString();
        assertThat(push.to(passenger.push()).getLast().body()).isEqualTo("Waiting is ₦25 a minute from now. Your PIN is " + pin + ".");
        post("/driver/trip/" + rideId + "/start", Map.of("pin", pin), near.token());
        post("/driver/trip/" + rideId + "/complete", null, near.token());
        assertThat(push.to(passenger.push()).getLast().body()).isEqualTo("Pay ₦1,102 in cash. Thanks for riding with Tin Ride.");
    }

    @Test
    void whenAnOfferRunsOutTheNextDriverIsPushed() throws Exception {
        Account first = driver(9.9231, 8.8891);
        Account second = driver(9.9000, 8.8800);
        String rideId = book(passenger(true).token());
        assertThat(push.to(first.push())).hasSize(1);

        clock.advance(Duration.ofSeconds(21));
        dispatch.offerWaitingRides(); // the sweeper's job, every few seconds
        assertThat(push.to(second.push())).hasSize(1);
        assertThat(push.to(second.push()).getFirst().data()).containsEntry("rideId", rideId);
    }

    @Test
    void aDriverWithTheAppClosedIsStillReachable() throws Exception {
        Account d = driver(9.9231, 8.8891);
        // No polls for 10 minutes (app in the background): still offered, by push
        clock.advance(Duration.ofMinutes(10));
        String rideId = book(passenger(true).token());
        assertThat(push.to(d.push())).hasSize(1);
        assertThat(push.to(d.push()).getFirst().data()).containsEntry("rideId", rideId);
    }

    @Test
    void passengersWhoSwitchedNotificationsOffGetNone() throws Exception {
        Account d = driver(9.9231, 8.8891);
        Account quiet = passenger(false);
        String rideId = book(quiet.token());
        post("/driver/requests/" + rideId + "/accept", null, d.token());
        assertThat(push.to(quiet.push())).isEmpty();
    }

    @Test
    void noDriverAndCancellationsAreToldToTheOtherSide() throws Exception {
        Account alone = passenger(true);
        book(alone.token());
        assertThat(push.to(alone.push()).getLast().title()).isEqualTo("No driver found");
        assertThat(push.to(alone.push()).getLast().body()).isEqualTo("No drivers are free right now. Tap to try again.");

        Account d = driver(9.9231, 8.8891);
        Account p = passenger(true);
        String second = book(p.token());
        post("/driver/requests/" + second + "/accept", null, d.token());
        post("/rides/" + second + "/cancel", null, p.token());
        assertThat(push.to(d.push()).getLast().title()).isEqualTo("The passenger cancelled");
    }

    @Test
    void theOldPhoneIsToldAtOnceWhenTheAccountMovesOrStops() throws Exception {
        // A passenger on phone 1 (registered for pushes), then logging in on phone 2
        String p = phone();
        post("/auth/register", Map.of("name", "Amina Musa", "phoneNumber", p, "state", "Plateau", "localGovernment", "Jos North"), null);
        String phone1 = post("/auth/validate-otp", Map.of("phoneNumber", p, "otp", codes.lastFor(p), "deviceID", "phone-1"), null)
                .get("data").get("token").asString();
        registerPush(phone1, "push-phone-1", true);
        clock.advance(Duration.ofMinutes(2));
        post("/auth/login", Map.of("phoneNumber", p), null);
        String phone2 = post("/auth/validate-otp", Map.of("phoneNumber", p, "otp", codes.lastFor(p), "deviceID", "phone-2"), null)
                .get("data").get("token").asString();
        registerPush(phone2, "push-phone-2", true);

        PushMessage told = push.to("push-phone-1").getLast();
        assertThat(told.silent()).isTrue();
        assertThat(told.data()).containsEntry("type", "logged_in_elsewhere");

        // From now on, ride updates go to phone 2 only (no driver online: "No driver found" at once)
        book(phone2);
        assertThat(push.to("push-phone-1")).hasSize(1);
        assertThat(push.to("push-phone-2")).isNotEmpty();

        // A suspended driver's phone hears at once too
        Account d = driver(9.9231, 8.8891);
        post("/admin/drivers/" + d.id() + "/suspend", Map.of("reason", "Commission unpaid"), adminToken);
        assertThat(push.to(d.push()).getLast().data()).containsEntry("type", "account_stopped");
    }

    @Test
    void afterLogoutThePhoneGetsNothing() throws Exception {
        Account d = driver(9.9231, 8.8891);
        post("/auth/logout", null, d.token());
        book(passenger(true).token());
        assertThat(push.to(d.push())).isEmpty();
    }
}
