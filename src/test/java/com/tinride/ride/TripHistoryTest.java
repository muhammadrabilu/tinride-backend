package com.tinride.ride;

import static org.assertj.core.api.Assertions.assertThat;

import com.tinride.TestSupport;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Trip history: the driver's Trips (37), the passenger's Activity (18) and trip details. A ride is ₦1,102, 5.2 km. */
@SpringBootTest(properties = {
        "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123",
        "tinride.auth.admin-phone=0909 111 0001",
        "tinride.photos.dir=target/test-photos",
        "tinride.rides.sweep-ms=3600000",
        "tinride.rides.offer-ms=3600000",
        "tinride.auth.codes-per-hour=1000",
})
@AutoConfigureMockMvc
@Import(TestSupport.class)
@ActiveProfiles("test")
class TripHistoryTest {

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

    @Test
    void theDriversTripsAndThisWeek() throws Exception {
        Driver d = driver();
        String passenger = ride(d);
        clock.advance(Duration.ofMinutes(1));
        ride(d);

        JsonNode trips = get("/driver/trips", d.token()).data();
        assertThat(trips.get("weekKept").asLong()).isEqualTo(959 * 2);
        assertThat(trips.get("weekTrips").asInt()).isEqualTo(2);
        assertThat(trips.get("weekDistanceKm").asDouble()).isEqualTo(10.4);
        assertThat(trips.get("rating").isNull()).as("no ratings yet").isTrue();
        assertThat(trips.get("hasMore").asBoolean()).isFalse();
        JsonNode first = trips.get("items").get(0);
        assertThat(first.get("title").asString()).isEqualTo("Terminus → Jos Main Market");
        assertThat(first.get("amount").asLong()).as("kept, after commission").isEqualTo(959);
        assertThat(first.get("person").asString()).isEqualTo("Amina M.");
        assertThat(first.get("distanceKm").asDouble()).isEqualTo(5.2);
        assertThat(first.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(trips.get("items").get(0).get("at").asLong()).isGreaterThan(trips.get("items").get(1).get("at").asLong());

        JsonNode details = get("/driver/trips/" + first.get("id").asString(), d.token()).data();
        assertThat(details.get("total").asLong()).isEqualTo(1102);
        assertThat(details.get("commission").asLong()).isEqualTo(143);
        assertThat(details.get("kept").asLong()).isEqualTo(959);
        assertThat(details.get("person").asString()).isEqualTo("Amina M.");
        assertThat(details.get("route").asString()).isEqualTo("fake_polyline");

        assertThat(get("/driver/trips?page=1", d.token()).data().get("items")).isEmpty();
        assertThat(get("/driver/trips?filter=late", d.token()).status()).isEqualTo(400);
        // Another driver can't open it, and a passenger can't use the driver's list
        assertThat(get("/driver/trips/" + first.get("id").asString(), driver(9.95, 8.90).token()).status()).isEqualTo(404);
        assertThat(get("/driver/trips", passenger).status()).isEqualTo(403);
    }

    @Test
    void aRideTheDriverCancelledStaysInTheirTripsAsCancelled() throws Exception {
        Driver near = driver();
        Driver far = driver(9.96, 8.91);
        String passenger = passenger();
        Reply booked = book(passenger);
        String rideId = booked.data().get("id").asString();
        assertThat(get("/driver/requests/next", near.token()).data().get("id").asString()).isEqualTo(rideId);
        post("/driver/requests/" + rideId + "/accept", null, near.token());
        assertThat(post("/driver/trip/" + rideId + "/cancel", null, near.token()).status()).isEqualTo(200);
        // Offered straight to the other driver (20 s to answer)
        drive(far, booked);

        JsonNode cancelled = get("/driver/trips?filter=cancelled", near.token()).data().get("items");
        assertThat(cancelled).hasSize(1);
        assertThat(cancelled.get(0).get("status").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.get(0).get("amount").isNull()).isTrue();
        assertThat(get("/driver/trips?filter=completed", near.token()).data().get("items")).isEmpty();
        JsonNode details = get("/driver/trips/" + rideId, near.token()).data();
        assertThat(details.get("status").asString()).isEqualTo("CANCELLED");
        assertThat(details.get("cancelReason").asString()).isEqualTo("You cancelled this trip; it went to another driver.");
        assertThat(details.get("commission").isNull()).isTrue();

        assertThat(get("/driver/trips?filter=completed", far.token()).data().get("items").get(0).get("id").asString()).isEqualTo(rideId);
        assertThat(get("/activity?tab=trips", passenger).data().get(0).get("status").asString()).isEqualTo("COMPLETED");
    }

    @Test
    void thePassengersActivityAndTripDetails() throws Exception {
        Driver d = driver();
        String passenger = ride(d);
        clock.advance(Duration.ofMinutes(1));
        String cancelledId = book(passenger).data().get("id").asString();
        post("/rides/" + cancelledId + "/cancel", null, passenger);

        JsonNode items = get("/activity?tab=trips", passenger).data();
        assertThat(items).hasSize(2);
        assertThat(items.get(0).get("status").asString()).isEqualTo("CANCELLED");
        assertThat(items.get(0).get("amount").isNull()).isTrue();
        JsonNode done = items.get(1);
        assertThat(done.get("amount").asLong()).as("the fare paid").isEqualTo(1102);
        assertThat(done.get("vehicle").asString()).isEqualTo("CAR");
        assertThat(done.get("person").isNull()).isTrue();

        JsonNode details = get("/rides/" + done.get("id").asString() + "/details", passenger).data();
        assertThat(details.get("total").asLong()).isEqualTo(1102);
        assertThat(details.get("tripFare").asLong()).isEqualTo(1102);
        assertThat(details.get("waitingFee").asLong()).isZero();
        assertThat(details.get("commission").isNull()).as("not for passengers").isTrue();
        assertThat(details.get("person").asString()).isEqualTo("Ibrahim Yakubu");
        assertThat(details.get("vehicleDetails").asString()).matches("Silver · Toyota Corolla · CM \\d+ JS");
        JsonNode cancelled = get("/rides/" + cancelledId + "/details", passenger).data();
        assertThat(cancelled.get("cancelReason").asString()).isEqualTo("You cancelled this ride.");
        assertThat(cancelled.get("total").isNull()).isTrue();

        // Only their own
        String other = passenger();
        assertThat(get("/activity?tab=trips", other).data()).isEmpty();
        assertThat(get("/rides/" + done.get("id").asString() + "/details", other).status()).isEqualTo(404);
        assertThat(get("/activity?tab=receipts", passenger).data()).isEmpty();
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

    private Reply upload(String token, byte[] bytes, Long amount) throws Exception {
        var b = MockMvcRequestBuilders.multipart("/driver/commission/receipt").file(new MockMultipartFile("file", "receipt.png", "image/png", bytes));
        if (amount != null) b.param("amount", amount.toString());
        return call(b.header("Authorization", "Bearer " + token));
    }

    /** A signed link, without a login. */
    private MockHttpServletResponse file(String url) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get(java.net.URI.create(url).getRawPath() + "?" + java.net.URI.create(url).getRawQuery()))
                .andReturn().getResponse();
    }

    private static JsonNode find(JsonNode items, String driverId) {
        for (JsonNode n : items) if (n.get("driverId").asString().equals(driverId)) return n;
        throw new AssertionError("No payment for driver " + driverId);
    }

    private String admin() throws Exception {
        if (adminToken == null) {
            post("/auth/login", Map.of("phoneNumber", "+2349091110001"), null);
            adminToken = post("/auth/validate-otp", Map.of("phoneNumber", "+2349091110001", "otp", codes.lastFor("+2349091110001"),
                    "deviceID", "admin"), null).data().get("token").asString();
        }
        return adminToken;
    }

    private String phone() {
        return "+234907000" + NEXT.getAndIncrement();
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
