package com.tinride.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.tinride.TestSupport;
import com.tinride.ride.RideRepository;
import com.tinride.ride.RideStatus;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Deleting an account, in the app and on the web page: at once, only the basic personal data, the number free to sign
 * up again; refused with a ride in progress, unpaid commission, or for admins.
 */
@SpringBootTest(properties = {
        "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123",
        "tinride.auth.admin-phone=0909 111 0002",
        "tinride.photos.dir=target/test-photos",
        "tinride.rides.sweep-ms=3600000",
        "tinride.rides.offer-ms=3600000",
        "tinride.auth.codes-per-hour=1000",
})
@AutoConfigureMockMvc
@Import(TestSupport.class)
@ActiveProfiles("test")
class AccountDeletionTest {

    private static final AtomicInteger NEXT = new AtomicInteger(8000);
    private static final Map<String, Object> MARKET = Map.of("id", "gp_market", "name", "Jos Main Market");
    private static final Map<String, Object> TERMINUS = Map.of("id", "gp_terminus", "name", "Terminus");

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired TestSupport.CapturedCodes codes;
    @Autowired TestSupport.TestClock clock;
    @Autowired TestSupport.FakePush push;
    @Autowired RideRepository rides;
    @Autowired DriverProfileRepository drivers;
    @Autowired UserRepository users;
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
        adminToken = null;
    }

    record Account(String id, String phone, String token, String refresh) {
    }

    /** Asks for a code in the app, then deletes with it. */
    private Reply deleteInApp(Account a) throws Exception {
        // Past the minute's wait after the login code
        clock.advance(Duration.ofMinutes(2));
        Reply sent = post("/users/me/delete/code", Map.of("channel", "SMS"), a.token());
        if (sent.status() != 200) return sent;
        clock.advance(Duration.ofSeconds(1));
        return post("/users/me/delete", Map.of("code", codes.lastFor(a.phone())), a.token());
    }

    @Test
    void aPassengerIsDeletedAtOnceAndTheNumberCanSignUpAgain() throws Exception {
        Driver d = driver();
        Account p = passengerAccount();
        drive(d, book(p.token()));
        post("/devices", Map.of("token", "push-old-" + p.phone(), "platform", "android", "rideUpdates", true), p.token());
        clock.advance(Duration.ofMinutes(2));

        assertThat(post("/users/me/delete/code", Map.of("channel", "SMS"), p.token()).status()).isEqualTo(200);
        clock.advance(Duration.ofSeconds(1));
        Reply wrong = post("/users/me/delete", Map.of("code", "000000"), p.token());
        assertThat(wrong.status()).isEqualTo(400);
        assertThat(wrong.message()).startsWith("That code isn't right.");
        Reply deleted = post("/users/me/delete", Map.of("code", codes.lastFor(p.phone())), p.token());
        assertThat(deleted.status()).as(deleted.body().toString()).isEqualTo(200);
        assertThat(deleted.message()).isEqualTo("Your account was deleted.");

        // Only the basic data is gone; the row stays for the trips
        tx.executeWithoutResult(s -> {
            User u = users.findById(java.util.UUID.fromString(p.id())).orElseThrow();
            assertThat(u.isDeleted()).isTrue();
            assertThat(u.getName()).isNull();
            assertThat(u.getEmail()).isNull();
            assertThat(u.getPhoneNumber()).startsWith("deleted-").hasSizeLessThanOrEqualTo(20);
        });
        // Logged out: the refresh token stops, and the phone is told
        assertThat(post("/auth/refresh", Map.of("token", p.refresh()), null).status()).isEqualTo(401);
        assertThat(push.sent).anySatisfy(e -> {
            assertThat(e.getKey()).isEqualTo("push-old-" + p.phone());
            assertThat(e.getValue().data().get("type")).isEqualTo("account_stopped");
        });
        // The driver still has the trip, without the name
        assertThat(get("/driver/trips", d.token()).data().get("items").get(0).get("person").asString()).isEqualTo("Deleted user");

        // The number is free: no account to log in to, and it signs up fresh
        assertThat(post("/auth/login", Map.of("phoneNumber", p.phone()), null).status()).isEqualTo(404);
        clock.advance(Duration.ofMinutes(2));
        Account again = passengerAccount(p.phone());
        assertThat(again.id()).isNotEqualTo(p.id());
        assertThat(get("/activity?tab=trips", again.token()).data()).as("a new account starts empty").isEmpty();
    }

    @Test
    void aDriverWhoOwesCommissionCantDeleteUntilItsPaid() throws Exception {
        Driver d = driver();
        String passenger = passenger();
        Reply booked = book(passenger);
        drive(d, booked);
        Account driver = new Account(d.id(), d.phone(), d.token(), null);

        Reply refused = post("/users/me/delete/code", Map.of("channel", "SMS"), d.token());
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.message()).isEqualTo("You owe ₦143 in commission. Pay it on the Commission screen first, then delete your account.");

        post("/admin/drivers/" + d.id() + "/payments", Map.of("amount", 143, "note", "Paid at the office"), admin());
        assertThat(post("/driver/availability", Map.of("online", true), d.token()).status()).isEqualTo(200);
        assertThat(deleteInApp(driver).status()).isEqualTo(200);

        assertThat(drivers.findById(java.util.UUID.fromString(d.id())).orElseThrow().isOnline()).as("offline at once").isFalse();
        JsonNode trip = get("/rides/" + booked.data().get("id").asString() + "/details", passenger).data();
        assertThat(trip.get("person").asString()).isEqualTo("Deleted user");
        JsonNode adminView = get("/admin/drivers/" + d.id(), admin()).data();
        assertThat(adminView.get("deleted").asBoolean()).isTrue();
        assertThat(adminView.get("name").asString()).isEqualTo("Deleted user");
        assertThat(adminView.get("phoneNumber").isNull()).isTrue();
    }

    @Test
    void aRideInProgressOrAnAdminAccountIsRefused() throws Exception {
        driver();
        Account p = passengerAccount();
        book(p.token());
        Reply busy = post("/users/me/delete/code", Map.of("channel", "SMS"), p.token());
        assertThat(busy.status()).isEqualTo(409);
        assertThat(busy.message()).isEqualTo("You have a ride in progress. Finish or cancel it first, then delete your account.");

        Reply adminRefused = post("/users/me/delete/code", Map.of(), admin());
        assertThat(adminRefused.status()).isEqualTo(403);
    }

    @Test
    void theWebPageDeletesByPhoneNumber() throws Exception {
        MockHttpServletResponse page = mvc.perform(MockMvcRequestBuilders.get("/delete-account")).andReturn().getResponse();
        assertThat(page.getStatus()).isEqualTo(200);
        assertThat(page.getContentType()).startsWith("text/html");
        assertThat(page.getContentAsString()).contains("Delete your account");

        String parkPhone = phone();
        post("/auth/register", Map.of("role", "park", "parkName", "Terminus Motor Park", "ownerName", "Musa Bello", "phoneNumber", parkPhone,
                "city", "Jos", "address", "Terminus, Jos", "vehicles", 12, "routes", java.util.List.of("Jos – Abuja")), null);
        post("/auth/validate-otp", Map.of("phoneNumber", parkPhone, "otp", codes.lastFor(parkPhone), "deviceID", "park-" + parkPhone), null);

        assertThat(post("/account/delete/code", Map.of("phoneNumber", "0807 999 9999", "channel", "SMS"), null).status()).isEqualTo(404);
        clock.advance(Duration.ofMinutes(2));
        Reply sent = post("/account/delete/code", Map.of("phoneNumber", parkPhone, "channel", "WHATSAPP"), null);
        assertThat(sent.status()).isEqualTo(200);
        assertThat(sent.message()).isEqualTo("We sent your code by WhatsApp.");
        assertThat(post("/account/delete", Map.of("phoneNumber", parkPhone, "code", "111111"), null).status()).isEqualTo(400);
        assertThat(post("/account/delete", Map.of("phoneNumber", parkPhone, "code", codes.lastFor(parkPhone)), null).status()).isEqualTo(200);
        assertThat(post("/auth/login", Map.of("phoneNumber", parkPhone), null).status()).isEqualTo(404);
    }

    private Account passengerAccount() throws Exception {
        return passengerAccount(phone());
    }

    private Account passengerAccount(String phone) throws Exception {
        Reply r = post("/auth/register", Map.of("name", "Amina Musa", "phoneNumber", phone, "email", "amina@example.com",
                "state", "Plateau", "localGovernment", "Jos North"), null);
        assertThat(r.status()).as(r.body().toString()).isEqualTo(200);
        JsonNode login = post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "p-" + phone), null).data();
        return new Account(login.get("user").get("id").asString(), phone, login.get("token").asString(), login.get("refreshToken").asString());
    }

    // ---- Helpers ----

    record Reply(int status, JsonNode body) {
        String message() { return body.get("message").asString(); }
        JsonNode data() { return body.get("data"); }
    }

    record Driver(String id, String phone, String token, String push) {
    }

    private Reply call(RequestBuilder request) throws Exception {
        MockHttpServletResponse r = mvc.perform(request).andReturn().getResponse();
        return new Reply(r.getStatus(), json.readTree(r.getContentAsString()));
    }

    private Reply post(String path, Object body, String token) throws Exception {
        var b = MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body == null ? Map.of() : body));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return call(b);
    }

    private Reply put(String path, Object body, String token) throws Exception {
        return call(MockMvcRequestBuilders.put(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))
                .header("Authorization", "Bearer " + token));
    }

    private Reply get(String path, String token) throws Exception {
        return call(MockMvcRequestBuilders.get(path).header("Authorization", "Bearer " + token));
    }

    private String admin() throws Exception {
        if (adminToken == null) {
            post("/auth/login", Map.of("phoneNumber", "+2349091110002"), null);
            adminToken = post("/auth/validate-otp", Map.of("phoneNumber", "+2349091110002", "otp", codes.lastFor("+2349091110002"),
                    "deviceID", "admin"), null).data().get("token").asString();
        }
        return adminToken;
    }

    private String phone() {
        return "+234907100" + NEXT.getAndIncrement();
    }

    private Driver driver() throws Exception {
        return driver(9.9240, 8.8895);
    }

    /** Approved, online in a car at [lat],[lng], with a push token. */
    private Driver driver(double lat, double lng) throws Exception {
        String phone = phone();
        post("/auth/register", Map.of("role", "driver", "firstName", "Ibrahim", "lastName", "Yakubu", "dateOfBirth", "1990-05-14",
                "gender", "MALE", "phoneNumber", phone), null);
        JsonNode login = post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "dr-" + phone), null).data();
        String id = login.get("user").get("id").asString();
        String token = login.get("token").asString();
        post("/admin/drivers/" + id + "/approve", Map.of("vehicleType", "CAR", "vehicleModel", "Toyota Corolla", "vehicleColor", "Silver",
                "plateNumber", "cm " + NEXT.getAndIncrement() + " js"), admin());
        String pushToken = "push-" + phone;
        post("/devices", Map.of("token", pushToken, "platform", "android", "rideUpdates", true), token);
        assertThat(post("/driver/availability", Map.of("online", true), token).status()).isEqualTo(200);
        post("/driver/location", Map.of("lat", lat, "lng", lng), token);
        return new Driver(id, phone, token, pushToken);
    }

    private String passenger() throws Exception {
        String phone = phone();
        post("/auth/register", Map.of("name", "Amina Musa", "phoneNumber", phone, "state", "Plateau", "localGovernment", "Jos North"), null);
        return post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "p-" + phone), null)
                .data().get("token").asString();
    }

    private Reply book(String passenger) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("pickup", TERMINUS, "dropoff", MARKET, "vehicle", "CAR", "goAndCome", false));
        body.put("quotedFare", 1102);
        Reply booked = post("/rides", body, passenger);
        assertThat(booked.status()).as(booked.body().toString()).isEqualTo(200);
        return booked;
    }

    /** [d] takes the ride from the pickup to the end. */
    private void drive(Driver d, Reply booked) throws Exception {
        String rideId = booked.data().get("id").asString();
        assertThat(get("/driver/requests/next", d.token()).data().get("id").asString()).isEqualTo(rideId);
        assertThat(post("/driver/requests/" + rideId + "/accept", null, d.token()).status()).isEqualTo(200);
        post("/driver/trip/" + rideId + "/arrived", null, d.token());
        post("/driver/trip/" + rideId + "/start", Map.of("pin", booked.data().get("pin").asString()), d.token());
        assertThat(post("/driver/trip/" + rideId + "/complete", null, d.token()).status()).isEqualTo(200);
    }

    /** A new passenger books and [d] drives the whole trip; returns the passenger's token. */
    private String ride(Driver d) throws Exception {
        String passenger = passenger();
        drive(d, book(passenger));
        return passenger;
    }

}
