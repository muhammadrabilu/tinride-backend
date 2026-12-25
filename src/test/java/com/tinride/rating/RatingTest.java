package com.tinride.rating;

import static org.assertj.core.api.Assertions.assertThat;

import com.tinride.TestSupport;
import com.tinride.ride.RideRepository;
import com.tinride.ride.RideStatus;
import com.tinride.user.DriverProfileRepository;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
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

/** Ratings after a trip, both ways: once per side, within 24 hours, averages shown from 3 ratings. */
@SpringBootTest(properties = {
        "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123",
        "tinride.auth.admin-phone=0909 111 0003",
        "tinride.photos.dir=target/test-photos",
        "tinride.rides.sweep-ms=3600000",
        "tinride.rides.offer-ms=3600000",
        "tinride.auth.codes-per-hour=1000",
})
@AutoConfigureMockMvc
@Import(TestSupport.class)
@ActiveProfiles("test")
class RatingTest {

    private static final AtomicInteger NEXT = new AtomicInteger(8000);
    private static final Map<String, Object> MARKET = Map.of("id", "gp_market", "name", "Jos Main Market");
    private static final Map<String, Object> TERMINUS = Map.of("id", "gp_terminus", "name", "Terminus");

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired TestSupport.CapturedCodes codes;
    @Autowired TestSupport.TestClock clock;
    @Autowired RideRepository rides;
    @Autowired DriverProfileRepository drivers;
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

    /** A new passenger rides with [d]; returns (passenger token, ride id). */
    private String[] trip(Driver d) throws Exception {
        String passenger = passenger();
        Reply booked = book(passenger);
        drive(d, booked);
        return new String[] {passenger, booked.data().get("id").asString()};
    }

    private String login(String phone) throws Exception {
        clock.advance(Duration.ofMinutes(2));
        post("/auth/login", Map.of("phoneNumber", phone), null);
        return post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "p-" + phone), null)
                .data().get("token").asString();
    }

    private Reply rate(String path, String token, int stars, List<String> tags, String note) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("stars", stars, "tags", tags));
        if (note != null) body.put("note", note);
        return post(path, body, token);
    }

    @Test
    void bothSidesRateOnceAndCantChangeIt() throws Exception {
        Driver d = driver();
        String[] t = trip(d);
        String passenger = t[0], rideId = t[1];

        JsonNode ride = get("/rides/" + rideId, passenger).data();
        assertThat(ride.get("canRate").asBoolean()).isTrue();
        assertThat(ride.has("myRating")).as("left out until rated").isFalse();

        assertThat(rate("/rides/" + rideId + "/rating", passenger, 6, List.of(), null).status()).isEqualTo(400);
        Reply badTag = rate("/rides/" + rideId + "/rating", passenger, 3, List.of("Didn't pay"), null);
        assertThat(badTag.status()).isEqualTo(400);
        assertThat(badTag.message()).startsWith("Choose from: Driving, Late");

        Reply given = rate("/rides/" + rideId + "/rating", passenger, 4, List.of("late"), "Ten minutes late");
        assertThat(given.status()).as(given.body().toString()).isEqualTo(200);
        assertThat(given.data().get("stars").asInt()).isEqualTo(4);
        assertThat(given.data().get("tags").get(0).asString()).as("the side's own spelling").isEqualTo("Late");
        Reply again = rate("/rides/" + rideId + "/rating", passenger, 5, List.of(), null);
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.message()).isEqualTo("You've already rated this trip.");

        ride = get("/rides/" + rideId, passenger).data();
        assertThat(ride.get("canRate").asBoolean()).isFalse();
        assertThat(ride.get("myRating").get("stars").asInt()).isEqualTo(4);
        assertThat(get("/rides/" + rideId + "/details", passenger).data().get("myRating").get("stars").asInt()).isEqualTo(4);

        // The driver's side is separate
        assertThat(get("/driver/trips/" + rideId, d.token()).data().get("canRate").asBoolean()).isTrue();
        assertThat(rate("/driver/trips/" + rideId + "/rating", d.token(), 5, List.of(), null).status()).isEqualTo(200);
        assertThat(rate("/driver/trips/" + rideId + "/rating", d.token(), 1, List.of("Rude"), null).status()).isEqualTo(409);
        JsonNode details = get("/driver/trips/" + rideId, d.token()).data();
        assertThat(details.get("myRating").get("stars").asInt()).isEqualTo(5);
        assertThat(details.get("canRate").asBoolean()).isFalse();
    }

    @Test
    void onlyTheirOwnCompletedTripWithin24Hours() throws Exception {
        Driver d = driver();
        String[] t = trip(d);
        // Someone else's trip
        assertThat(rate("/rides/" + t[1] + "/rating", passenger(), 5, List.of(), null).status()).isEqualTo(404);
        assertThat(rate("/driver/trips/" + t[1] + "/rating", driver(9.95, 8.90).token(), 5, List.of(), null).status()).isEqualTo(404);
        // Not finished yet
        String waiting = passenger();
        String searching = book(waiting).data().get("id").asString();
        assertThat(rate("/rides/" + searching + "/rating", waiting, 5, List.of(), null).message()).isEqualTo("You can rate a trip once it's completed.");
        // Too late (logged in afresh: a day on, the old access token has expired)
        String phone = phone();
        post("/auth/register", Map.of("name", "Amina Musa", "phoneNumber", phone, "state", "Plateau", "localGovernment", "Jos North"), null);
        post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "p-" + phone), null);
        Reply booked = book(login(phone));
        drive(d, booked);
        String lateRide = booked.data().get("id").asString();
        clock.advance(Duration.ofHours(25));
        String token = login(phone);
        assertThat(get("/rides/" + lateRide, token).data().get("canRate").asBoolean()).isFalse();
        Reply late = rate("/rides/" + lateRide + "/rating", token, 5, List.of(), null);
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.message()).isEqualTo("Trips can be rated for 24 hours after they end.");
    }

    @Test
    void averagesShowFromThreeRatingsEverywhere() throws Exception {
        Driver d = driver();
        int[] stars = {5, 4, 3};
        String lastPassenger = null;
        for (int i = 0; i < stars.length; i++) {
            String[] t = trip(d);
            rate("/rides/" + t[1] + "/rating", t[0], stars[i], List.of(), null);
            rate("/driver/trips/" + t[1] + "/rating", d.token(), 5, List.of(), null);
            if (i < 2) assertThat(get("/driver/trips", d.token()).data().get("rating").isNull()).as("not with %d", i + 1).isTrue();
            lastPassenger = t[0];
            clock.advance(Duration.ofMinutes(1));
        }
        assertThat(get("/driver/trips", d.token()).data().get("rating").asDouble()).isEqualTo(4.0);
        assertThat(get("/users/me", d.token()).data().get("rating").asDouble()).isEqualTo(4.0);
        // Each passenger has one rating: not shown yet
        assertThat(get("/users/me", lastPassenger).data().get("rating").isNull()).isTrue();

        // The next passenger sees it once the driver accepts
        String next = passenger();
        Reply booked = book(next);
        String rideId = booked.data().get("id").asString();
        get("/driver/requests/next", d.token());
        post("/driver/requests/" + rideId + "/accept", null, d.token());
        assertThat(get("/rides/active", next).data().get("driver").get("rating").asDouble()).isEqualTo(4.0);

        JsonNode admin = get("/admin/drivers/" + d.id(), admin()).data();
        assertThat(admin.get("rating").asDouble()).isEqualTo(4.0);
        assertThat(admin.get("ratingCount").asInt()).isEqualTo(3);
        assertThat(admin.get("lowRating").asBoolean()).isFalse();
    }

    @Test
    void hqSeesALowRatedDriverAndTheirRatings() throws Exception {
        Driver d = driver();
        for (int i = 0; i < 10; i++) {
            String[] t = trip(d);
            rate("/rides/" + t[1] + "/rating", t[0], i == 0 ? 1 : 3, i == 0 ? List.of("Rude", "Driving") : List.of(), i == 0 ? "Shouted at me" : null);
            clock.advance(Duration.ofMinutes(1));
        }
        JsonNode admin = get("/admin/drivers/" + d.id(), admin()).data();
        assertThat(admin.get("rating").asDouble()).isEqualTo(2.8);
        assertThat(admin.get("lowRating").asBoolean()).isTrue();
        assertThat(get("/admin/overview", admin()).data().get("driversLowRating").asLong()).isGreaterThanOrEqualTo(1);

        JsonNode list = get("/admin/drivers/" + d.id() + "/ratings", admin()).data();
        assertThat(list).hasSize(10);
        JsonNode oldest = list.get(9);
        assertThat(oldest.get("stars").asInt()).isEqualTo(1);
        assertThat(oldest.get("tags").toString()).isEqualTo("[\"Rude\",\"Driving\"]");
        assertThat(oldest.get("note").asString()).isEqualTo("Shouted at me");
        assertThat(oldest.get("rideTitle").asString()).isEqualTo("Terminus → Jos Main Market");
    }

    // ---- Helpers ----

    record Reply(int status, JsonNode body) {
        String message() { return body.get("message").asString(); }
        JsonNode data() { return body.get("data"); }
    }

    record Driver(String id, String token, String push) {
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
            post("/auth/login", Map.of("phoneNumber", "+2349091110003"), null);
            adminToken = post("/auth/validate-otp", Map.of("phoneNumber", "+2349091110003", "otp", codes.lastFor("+2349091110003"),
                    "deviceID", "admin"), null).data().get("token").asString();
        }
        return adminToken;
    }

    private String phone() {
        return "+234907200" + NEXT.getAndIncrement();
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
        return new Driver(id, token, pushToken);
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
