package com.tinride.ride;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Booking to the end of the trip, as the passenger and driver apps call it (docs/api/rides.md, driver.md, admin.md).
 * Google is faked: every route is 5.2 km and 14 minutes, so a car at normal demand costs ₦1,102.
 */
@SpringBootTest(properties = {
        "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123",
        "tinride.auth.admin-phone=0909 111 0001",
        "tinride.photos.dir=target/test-photos",
        "tinride.rides.sweep-ms=3600000",
        // The offering job off: tests drive it with the test clock
        "tinride.rides.offer-ms=3600000",
        // The admin logs in for each test; the hourly code limit is tested in AuthApiTest
        "tinride.auth.codes-per-hour=1000",
})
@AutoConfigureMockMvc
@Import(TestSupport.class)
// Real codes (captured by TestSupport), not the dev profile's fixed one
@ActiveProfiles("test")
class RideFlowTest {

    private static final AtomicInteger NEXT = new AtomicInteger(2000);
    private static final Map<String, Object> MARKET = Map.of("id", "gp_market", "name", "Jos Main Market");
    private static final Map<String, Object> TERMINUS = Map.of("id", "gp_terminus", "name", "Terminus");

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired TestSupport.CapturedCodes codes;
    @Autowired TestSupport.TestClock clock;
    @Autowired TestSupport.FakeMaps maps;
    @Autowired RideRepository rides;
    @Autowired DriverProfileRepository drivers;
    @Autowired TransactionTemplate tx;
    /** The admin's token for this test (one login: codes are limited to one a minute per number). */
    private String adminToken;

    /** Each test starts with no ride waiting and every driver offline, so tests don't pick up each other's rides. */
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

    record Reply(int status, JsonNode body) {
        String message() { return body.get("message").asString(); }
        JsonNode data() { return body.get("data"); }
    }

    private Reply call(RequestBuilder request) throws Exception {
        MockHttpServletResponse r = mvc.perform(request).andReturn().getResponse();
        return new Reply(r.getStatus(), json.readTree(r.getContentAsString()));
    }

    private Reply post(String path, Object body, String token) throws Exception {
        var b = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body == null ? Map.of() : body));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return call(b);
    }

    private Reply get(String path, String token) throws Exception {
        return call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).header("Authorization", "Bearer " + token));
    }

    /** Logs in again; the clock moves past the one-code-a-minute limit, so drivers' last polls go stale too. */
    private String login(String phone) throws Exception {
        clock.advance(Duration.ofMinutes(2));
        return loginNow(phone);
    }

    private String loginNow(String phone) throws Exception {
        post("/auth/login", Map.of("phoneNumber", phone), null);
        return post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "d-" + phone), null)
                .data().get("token").asString();
    }

    private String newPhone() {
        return "+234906000" + NEXT.getAndIncrement();
    }

    private String passenger() throws Exception {
        String phone = newPhone();
        post("/auth/register", Map.of("name", "Amina Musa", "phoneNumber", phone, "state", "Plateau", "localGovernment", "Jos North"), null);
        return post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "p"), null)
                .data().get("token").asString();
    }

    record Driver(String id, String token, String refresh) {
    }

    /** A driver approved by Tin HQ with a vehicle of [type], online at [lat],[lng]. */
    private Driver driver(String type, double lat, double lng) throws Exception {
        Driver d = pendingDriver();
        approve(d.id(), type);
        assertThat(post("/driver/availability", Map.of("online", true), d.token()).status()).isEqualTo(200);
        assertThat(post("/driver/location", Map.of("lat", lat, "lng", lng), d.token()).status()).isEqualTo(200);
        return d;
    }

    private Driver pendingDriver() throws Exception {
        String phone = newPhone();
        post("/auth/register", Map.of("role", "driver", "firstName", "Ibrahim", "lastName", "Yakubu", "dateOfBirth", "1990-05-14",
                "gender", "MALE", "phoneNumber", phone), null);
        JsonNode login = post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "dr"), null).data();
        return new Driver(login.get("user").get("id").asString(), login.get("token").asString(), login.get("refreshToken").asString());
    }

    private String admin() throws Exception {
        if (adminToken == null) adminToken = loginNow("+2349091110001");
        return adminToken;
    }

    private Reply approve(String driverId, String type) throws Exception {
        return post("/admin/drivers/" + driverId + "/approve",
                Map.of("vehicleType", type, "vehicleModel", "Toyota Corolla", "vehicleColor", "Silver", "plateNumber", "plt " + NEXT.getAndIncrement() + " js"), admin());
    }

    private Reply book(String token, String vehicle, long quotedFare) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("pickup", TERMINUS, "dropoff", MARKET, "vehicle", vehicle, "goAndCome", false));
        body.put("quotedFare", quotedFare);
        return post("/rides", body, token);
    }

    @Test
    void bookAcceptAndRideToTheEnd() throws Exception {
        Driver driver = driver("CAR", 9.9240, 8.8895);
        String passenger = passenger();

        Reply estimate = post("/rides/estimate", Map.of("pickup", TERMINUS, "dropoff", MARKET, "goAndCome", false), passenger);
        assertThat(estimate.status()).isEqualTo(200);
        assertThat(estimate.data().get("distanceKm").asDouble()).isEqualTo(5.2);
        assertThat(estimate.data().get("durationMin").asInt()).isEqualTo(14);
        assertThat(estimate.data().get("highDemand").asBoolean()).isFalse();
        assertThat(estimate.data().get("route").asString()).isEqualTo("fake_polyline");
        JsonNode car = estimate.data().get("options").get(0);
        assertThat(car.get("vehicle").asString()).isEqualTo("CAR");
        assertThat(car.get("fare").asLong()).isEqualTo(1102);
        assertThat(car.get("pickupEtaMin").asInt()).isEqualTo(1);
        assertThat(estimate.data().get("options").get(1).get("pickupEtaMin").isNull()).as("no keke online").isTrue();

        Reply booked = book(passenger, "CAR", 1102);
        assertThat(booked.status()).isEqualTo(200);
        assertThat(booked.data().get("status").asString()).isEqualTo("SEARCHING");
        String rideId = booked.data().get("id").asString();
        String pin = booked.data().get("pin").asString();
        assertThat(pin).matches("\\d{4}");
        assertThat(booked.data().get("pickup").get("lat").asDouble()).isEqualTo(9.9230);

        Reply offer = get("/driver/requests/next", driver.token());
        assertThat(offer.data().get("id").asString()).isEqualTo(rideId);
        assertThat(offer.data().get("fare").asLong()).isEqualTo(1102);
        assertThat(offer.data().get("commission").asLong()).isEqualTo(143);
        assertThat(offer.data().get("driverKeeps").asLong()).isEqualTo(959);
        assertThat(offer.data().get("expiresInSec").asInt()).isEqualTo(20);
        assertThat(post("/driver/requests/" + rideId + "/accept", null, driver.token()).status()).isEqualTo(200);

        Reply accepted = get("/rides/" + rideId, passenger);
        assertThat(accepted.data().get("status").asString()).isEqualTo("ACCEPTED");
        assertThat(accepted.data().get("driver").get("name").asString()).isEqualTo("Ibrahim Yakubu");
        assertThat(accepted.data().get("driver").get("plateNumber").asString()).matches("PLT \\d+ JS");
        assertThat(accepted.data().get("driver").get("ninVerified").asBoolean()).isTrue();
        assertThat(accepted.data().get("driverLocation").get("lat").asDouble()).isEqualTo(9.9240);
        assertThat(accepted.data().get("driverEtaMin").asInt()).isEqualTo(1);

        Reply trip = get("/driver/trip", driver.token());
        assertThat(trip.data().get("status").asString()).isEqualTo("TO_PICKUP");
        assertThat(trip.data().get("passenger").get("name").asString()).isEqualTo("Amina Musa");
        assertThat(trip.data().has("pin")).as("the driver doesn't see the PIN").isFalse();

        assertThat(post("/driver/trip/" + rideId + "/arrived", null, driver.token()).data().get("status").asString()).isEqualTo("ARRIVED");
        clock.advance(Duration.ofSeconds(200)); // 3 whole minutes waited: ₦75
        assertThat(get("/rides/" + rideId, passenger).data().get("fareSoFar").asLong()).isEqualTo(1177);

        Reply wrongPin = post("/driver/trip/" + rideId + "/start", Map.of("pin", pin.equals("0000") ? "1111" : "0000"), driver.token());
        assertThat(wrongPin.status()).isEqualTo(422);
        assertThat(wrongPin.message()).isEqualTo("That PIN isn't right. Ask the passenger for their 4-digit PIN.");
        assertThat(post("/driver/trip/" + rideId + "/start", Map.of("pin", pin), driver.token()).data().get("status").asString())
                .isEqualTo("IN_TRIP");
        clock.advance(Duration.ofMinutes(10));
        Reply done = post("/driver/trip/" + rideId + "/complete", null, driver.token());
        assertThat(done.data().get("status").asString()).isEqualTo("COMPLETED");
        assertThat(done.data().get("fare").asLong()).as("waiting stops when the trip starts").isEqualTo(1177);

        Reply finished = get("/rides/" + rideId, passenger);
        assertThat(finished.data().get("status").asString()).isEqualTo("COMPLETED");
        assertThat(finished.data().get("fareSoFar").asLong()).isEqualTo(1177);
        assertThat(get("/driver/trip", driver.token()).data().isNull()).isTrue();
        assertThat(get("/rides/active", passenger).data().isNull()).isTrue();

        JsonNode summary = get("/driver/summary", driver.token()).data();
        assertThat(summary.get("todayTrips").asInt()).isEqualTo(1);
        assertThat(summary.get("todayEarnings").asLong()).isEqualTo(1177 - 153);
        assertThat(summary.get("commissionOwed").asLong()).isEqualTo(153);
        assertThat(get("/places/recent", passenger).data().get(0).get("name").asString()).isEqualTo("Jos Main Market");
    }

    @Test
    void theQuotedPriceMustStillHold() throws Exception {
        // A driver online, so the first ride keeps waiting (with nobody, it's cancelled at once)
        driver("CAR", 9.9231, 8.8891);
        String passenger = passenger();
        Reply r = book(passenger, "CAR", 999);
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.message()).isEqualTo("The price has changed to ₦1,102. Check it and book again.");

        assertThat(book(passenger, "CAR", 1102).status()).isEqualTo(200);
        Reply second = book(passenger, "KEKE", 771);
        assertThat(second.status()).isEqualTo(409);
        assertThat(second.message()).isEqualTo("You already have a ride on the way. Open it from Home.");
    }

    @Test
    void theNearestDriverIsOfferedFirstThenTheNext() throws Exception {
        Driver far = driver("CAR", 9.8000, 8.8500);
        Driver near = driver("CAR", 9.9231, 8.8891);
        String rideId = book(passenger(), "CAR", 1102).data().get("id").asString();

        assertThat(get("/driver/requests/next", far.token()).data().isNull()).as("the nearer driver goes first").isTrue();
        assertThat(get("/driver/requests/next", near.token()).data().get("id").asString()).isEqualTo(rideId);
        assertThat(post("/driver/requests/" + rideId + "/skip", null, near.token()).status()).isEqualTo(200);
        assertThat(get("/driver/requests/next", far.token()).data().get("id").asString()).isEqualTo(rideId);
        assertThat(get("/driver/requests/next", near.token()).data().isNull()).as("not offered again after a skip").isTrue();
    }

    @Test
    void onlyTheDriverOfferedCanAcceptAndAnOfferRunsOut() throws Exception {
        Driver a = driver("CAR", 9.9231, 8.8891);
        Driver b = driver("CAR", 9.9000, 8.8800);
        String rideId = book(passenger(), "CAR", 1102).data().get("id").asString();
        assertThat(get("/driver/requests/next", a.token()).data().get("id").asString()).isEqualTo(rideId);

        Reply notYours = post("/driver/requests/" + rideId + "/accept", null, b.token());
        assertThat(notYours.status()).isEqualTo(409);
        assertThat(notYours.message()).isEqualTo("This request is no longer available.");

        clock.advance(Duration.ofSeconds(21));
        assertThat(post("/driver/requests/" + rideId + "/accept", null, a.token()).status()).as("too late").isEqualTo(409);
        assertThat(get("/driver/requests/next", b.token()).data().get("id").asString()).isEqualTo(rideId);
        assertThat(post("/driver/requests/" + rideId + "/accept", null, b.token()).status()).isEqualTo(200);
    }

    @Test
    void ridesGoOnlyToTheRightVehicleAndToDriversStillPolling() throws Exception {
        Driver keke = driver("KEKE", 9.9231, 8.8891);
        Driver car = driver("CAR", 9.9231, 8.8891);
        String rideId = book(passenger(), "CAR", 1102).data().get("id").asString();
        assertThat(get("/driver/requests/next", keke.token()).data().isNull()).isTrue();

        // The car driver closed the app 40 s ago (no polls): a fresh car driver gets it
        clock.advance(Duration.ofSeconds(40));
        Driver fresh = driver("CAR", 9.9100, 8.8800);
        assertThat(get("/driver/requests/next", fresh.token()).data().get("id").asString()).isEqualTo(rideId);
        assertThat(car).isNotNull();
    }

    @Test
    void withNoDriverAroundTheRideIsCancelledAtOnce() throws Exception {
        String passenger = passenger();
        String rideId = book(passenger, "MOTORCYCLE", 606).data().get("id").asString();
        // The passenger's next poll, without waiting the 3 minutes
        Reply r = get("/rides/" + rideId, passenger);
        assertThat(r.data().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(r.data().get("cancelReason").asString()).isEqualTo(RideService.NO_DRIVERS);
        assertThat(r.data().get("noDriverFound").asBoolean()).isTrue();
        // Try again: a new booking with a fresh price works straight away
        assertThat(book(passenger, "MOTORCYCLE", 606).status()).isEqualTo(200);
    }

    @Test
    void whenEveryDriverSkipsTheRideIsCancelled() throws Exception {
        Driver only = driver("KEKE", 9.9231, 8.8891);
        String passenger = passenger();
        String rideId = book(passenger, "KEKE", 771).data().get("id").asString();
        assertThat(get("/driver/requests/next", only.token()).data().get("id").asString()).isEqualTo(rideId);
        assertThat(get("/rides/" + rideId, passenger).data().get("status").asString()).as("offered: still searching").isEqualTo("SEARCHING");
        post("/driver/requests/" + rideId + "/skip", null, only.token());
        Reply r = get("/rides/" + rideId, passenger);
        assertThat(r.data().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(r.data().get("noDriverFound").asBoolean()).isTrue();
    }

    @Test
    void stillCancelledAfter3MinutesWhenDriversKeepLettingItRunOut() throws Exception {
        Driver d = driver("CAR", 9.9231, 8.8891);
        String passenger = passenger();
        String rideId = book(passenger, "CAR", 1102).data().get("id").asString();
        get("/driver/requests/next", d.token());
        clock.advance(Duration.ofMinutes(3).plusSeconds(1));
        Reply r = get("/rides/" + rideId, passenger);
        assertThat(r.data().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(r.data().get("noDriverFound").asBoolean()).isTrue();
    }

    @Test
    void cancelling() throws Exception {
        Driver driver = driver("CAR", 9.9231, 8.8891);
        String passenger = passenger();
        String rideId = book(passenger, "CAR", 1102).data().get("id").asString();
        get("/driver/requests/next", driver.token());
        post("/driver/requests/" + rideId + "/accept", null, driver.token());

        // The driver cancels: the ride looks for someone else (another driver is online), not them
        Driver other = driver("CAR", 9.9200, 8.8880);
        Reply driverCancel = post("/driver/trip/" + rideId + "/cancel", null, driver.token());
        assertThat(driverCancel.message()).isEqualTo("Trip cancelled. We're finding the passenger another driver.");
        assertThat(get("/rides/" + rideId, passenger).data().get("status").asString()).isEqualTo("SEARCHING");
        assertThat(get("/driver/requests/next", driver.token()).data().isNull()).isTrue();

        get("/driver/requests/next", other.token());
        post("/driver/requests/" + rideId + "/accept", null, other.token());
        post("/driver/trip/" + rideId + "/arrived", null, other.token());
        Reply cancelled = post("/rides/" + rideId + "/cancel", null, passenger);
        assertThat(cancelled.data().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.data().get("noDriverFound").asBoolean()).as("the passenger cancelled: no Try again").isFalse();
        assertThat(get("/driver/trip", other.token()).data().isNull()).isTrue();

        // Once the trip has started, the passenger can't cancel (the first driver is offline now, so it goes to the other)
        post("/driver/availability", Map.of("online", false), driver.token());
        String second = book(passenger, "CAR", 1102).data().get("id").asString();
        get("/driver/requests/next", other.token());
        post("/driver/requests/" + second + "/accept", null, other.token());
        post("/driver/trip/" + second + "/arrived", null, other.token());
        String pin = get("/rides/" + second, passenger).data().get("pin").asString();
        post("/driver/trip/" + second + "/start", Map.of("pin", pin), other.token());
        Reply tooLate = post("/rides/" + second + "/cancel", null, passenger);
        assertThat(tooLate.status()).isEqualTo(409);
        assertThat(tooLate.message()).isEqualTo("Your trip has started, so it can't be cancelled. Use SOS if you need help.");
    }

    @Test
    void thePassengerChecksTheDriversCard() throws Exception {
        Driver driver = driver("CAR", 9.9231, 8.8891);
        Driver someoneElse = driver("KEKE", 9.9, 8.9);
        String passenger = passenger();
        String rideId = book(passenger, "CAR", 1102).data().get("id").asString();
        get("/driver/requests/next", driver.token());
        post("/driver/requests/" + rideId + "/accept", null, driver.token());

        JsonNode card = get("/driver/id-card", driver.token()).data();
        assertThat(card.get("approved").asBoolean()).isTrue();
        assertThat(card.get("idNumber").asString()).matches("TR-JOS-\\d{5}");
        String otherQr = get("/driver/id-card", someoneElse.token()).data().get("qr").asString();

        Reply wrong = post("/rides/" + rideId + "/verify-driver", Map.of("code", otherQr), passenger);
        assertThat(wrong.data().get("valid").asBoolean()).isFalse();
        Reply forged = post("/rides/" + rideId + "/verify-driver", Map.of("code", card.get("idNumber").asString() + ".0000000000000000"), passenger);
        assertThat(forged.data().get("valid").asBoolean()).isFalse();
        Reply right = post("/rides/" + rideId + "/verify-driver", Map.of("code", card.get("qr").asString()), passenger);
        assertThat(right.data().get("valid").asBoolean()).isTrue();
        assertThat(get("/rides/" + rideId, passenger).data().get("driverVerified").asBoolean()).isTrue();
    }

    @Test
    void driversNeedTinHqsApproval() throws Exception {
        Driver d = pendingDriver();
        Reply notYet = post("/driver/availability", Map.of("online", true), d.token());
        assertThat(notYet.status()).isEqualTo(403);
        assertThat(notYet.message()).isEqualTo("Tin HQ hasn't approved your account yet. Visit the office to finish your registration.");
        JsonNode onboarding = get("/driver/onboarding", d.token()).data();
        assertThat(onboarding.get("approved").asBoolean()).isFalse();
        assertThat(onboarding.get("step").asInt()).isEqualTo(2);
        assertThat(onboarding.get("status").asString()).isEqualTo("PENDING");

        String admin = admin();
        JsonNode pending = get("/admin/drivers?status=pending", admin).data();
        assertThat(pending.get("total").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(pending.get("items").findValuesAsString("id")).contains(d.id());
        assertThat(get("/admin/overview", admin).data().get("driversWaitingForApproval").asLong()).isGreaterThanOrEqualTo(1);

        Reply missing = post("/admin/drivers/" + d.id() + "/approve", Map.of("vehicleType", "CAR"), admin);
        assertThat(missing.message()).isEqualTo("Enter the vehicle's make and model, e.g. Toyota Corolla.");
        Reply approved = approve(d.id(), "KEKE");
        assertThat(approved.data().get("status").asString()).isEqualTo("APPROVED");
        assertThat(approved.data().get("idNumber").asString()).matches("TR-JOS-\\d{5}");
        assertThat(post("/driver/availability", Map.of("online", true), d.token()).data().get("online").asBoolean()).isTrue();

        Reply suspended = post("/admin/drivers/" + d.id() + "/suspend", Map.of("reason", "Commission unpaid"), admin);
        assertThat(suspended.data().get("status").asString()).isEqualTo("SUSPENDED");
        // Logged out: the refresh token is refused (the access token runs out within 15 minutes)
        assertThat(post("/auth/refresh", Map.of("token", d.refresh()), null).status()).as("logged out").isEqualTo(401);
        String again = login(get("/admin/drivers/" + d.id(), admin).data().get("phoneNumber").asString());
        Reply blocked = post("/driver/availability", Map.of("online", true), again);
        assertThat(blocked.message()).isEqualTo("Your account is suspended: Commission unpaid. Call Tin HQ to sort it out.");

        Driver rejected = pendingDriver();
        post("/admin/drivers/" + rejected.id() + "/reject", Map.of("reason", "Licence expired"), admin);
        String back = login(get("/admin/drivers/" + rejected.id(), admin).data().get("phoneNumber").asString());
        JsonNode why = get("/driver/onboarding", back).data();
        assertThat(why.get("status").asString()).isEqualTo("REJECTED");
        assertThat(why.get("statusReason").asString()).isEqualTo("Licence expired");
    }

    /** HQ records the vehicle at the office visit, then approves without typing it again; or edits it later. */
    @Test
    void hqAddsTheVehicleSeparately() throws Exception {
        Driver d = pendingDriver();
        String admin = admin();
        Reply noVehicle = post("/admin/drivers/" + d.id() + "/approve", null, admin);
        assertThat(noVehicle.status()).isEqualTo(400);
        assertThat(noVehicle.message()).isEqualTo("Add the vehicle checked at the office before approving.");

        String plate = "PLT " + NEXT.getAndIncrement() + " JS";
        Reply saved = call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/admin/drivers/" + d.id() + "/vehicle")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("vehicleType", "MOTORCYCLE", "vehicleModel", "Bajaj Boxer",
                        "vehicleColor", "Red", "plateNumber", "  " + plate.toLowerCase().replace(" ", "  ") + " "))));
        assertThat(saved.status()).isEqualTo(200);
        assertThat(saved.message()).isEqualTo("Vehicle saved.");
        assertThat(saved.data().get("plateNumber").asString()).isEqualTo(plate);
        assertThat(saved.data().get("status").asString()).as("still waiting for approval").isEqualTo("PENDING");

        Reply approved = post("/admin/drivers/" + d.id() + "/approve", null, admin);
        assertThat(approved.data().get("status").asString()).isEqualTo("APPROVED");
        assertThat(approved.data().get("vehicleModel").asString()).isEqualTo("Bajaj Boxer");

        // The same plate on another driver is refused
        Driver other = pendingDriver();
        Reply taken = call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/admin/drivers/" + other.id() + "/vehicle")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("vehicleType", "CAR", "vehicleModel", "Toyota Camry",
                        "vehicleColor", "Black", "plateNumber", plate))));
        assertThat(taken.status()).isEqualTo(409);
        assertThat(taken.message()).isEqualTo("Another driver already has plate " + plate + ": Ibrahim Yakubu. Check the plate.");
    }

    /** HQ changes the price per km in the admin app: new quotes use it; a ride booked before keeps its price. */
    @Test
    void hqSetsTheFares() throws Exception {
        String admin = admin();
        JsonNode current = get("/admin/fares", admin).data();
        assertThat(current.get("rules").get("perKm").asLong()).isEqualTo(100);
        assertThat(current.get("exampleFares").get("CAR").asLong()).as("5 km, 15 min: 350 + 500 + 225, + 2%").isEqualTo(1097);

        String passenger = passenger();
        Driver d = driver("CAR", 9.9231, 8.8891);
        String before = book(passenger, "CAR", 1102).data().get("id").asString();

        Map<String, Object> rules = new HashMap<>(json.convertValue(current.get("rules"), Map.class));
        rules.put("perKm", 120);
        rules.put("waitingFeePerMinute", 40);
        Reply saved = call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/admin/fares")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(rules)));
        assertThat(saved.message()).isEqualTo("Fares saved. New quotes use them now.");
        assertThat(saved.data().get("rules").get("perKm").asLong()).isEqualTo(120);
        assertThat(saved.data().get("updatedBy").asString()).contains("+2349091110001");

        // New quote: 350 + 624 + 210 = 1184, + 2% = 1208
        JsonNode quote = post("/rides/estimate", Map.of("pickup", TERMINUS, "dropoff", MARKET), passenger()).data();
        assertThat(quote.get("options").get(0).get("fare").asLong()).isEqualTo(1208);
        // The ride booked before keeps ₦1,102 and its ₦25 waiting fee
        JsonNode old = get("/rides/" + before, passenger).data();
        assertThat(old.get("fare").asLong()).isEqualTo(1102);
        assertThat(old.get("waitingFeePerMin").asLong()).isEqualTo(25);

        // Settings left out keep their values (the admin app once sent only the changed ones)
        Reply partial = call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/admin/fares")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON).content("{\"perMinute\": 20}"));
        assertThat(partial.status()).isEqualTo(200);
        assertThat(partial.data().get("rules").get("perMinute").asLong()).isEqualTo(20);
        assertThat(partial.data().get("rules").get("perKm").asLong()).as("unchanged").isEqualTo(120);
        assertThat(partial.data().get("rules").get("kekeFactor").asDouble()).isEqualTo(0.7);
        rules.put("perMinute", 15);

        rules.put("commissionPercent", 80);
        Reply bad = call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/admin/fares")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(rules)));
        assertThat(bad.status()).isEqualTo(400);
        assertThat(bad.message()).isEqualTo("Commission must be between 0% and 50%.");
        assertThat(get("/admin/fares", passenger).status()).isEqualTo(403);

        // Back to the spec's prices for the other tests
        rules.put("perKm", 100);
        rules.put("waitingFeePerMinute", 25);
        rules.put("commissionPercent", 13.0);
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/admin/fares")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(rules)));
        assertThat(d).isNotNull();
    }

    @Test
    void eachAppOnlyReachesItsOwnPartOfTheApi() throws Exception {
        String passenger = passenger();
        Driver driver = pendingDriver();
        Reply r = get("/driver/summary", passenger);
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.message()).isEqualTo("This isn't available for your account.");
        assertThat(book(driver.token(), "CAR", 1102).status()).isEqualTo(403);
        assertThat(get("/admin/overview", passenger).status()).isEqualTo(403);
        assertThat(get("/admin/drivers", driver.token()).status()).isEqualTo(403);
    }

    @Test
    void placeSearchAndCurrentLocation() throws Exception {
        String passenger = passenger();
        JsonNode found = get("/places/search?q=market", passenger).data();
        assertThat(found.get(0).get("id").asString()).isEqualTo("gp_market");
        assertThat(found.get(0).get("lat").isNull()).as("coordinates come with the details").isTrue();
        assertThat(get("/places/search?q=m", passenger).data().size()).as("too short to search").isZero();

        JsonNode here = get("/places/reverse?lat=9.92&lng=8.89", passenger).data();
        assertThat(here.get("name").asString()).isEqualTo("Bauchi Road");
        assertThat(here.get("lat").asDouble()).isEqualTo(9.92);

        // A place's coordinates are looked up once, then reused
        int before = maps.detailCalls.get();
        post("/rides/estimate", Map.of("pickup", Map.of("id", "gp_rayfield", "name", "Rayfield"), "dropoff", MARKET), passenger);
        post("/rides/estimate", Map.of("pickup", Map.of("id", "gp_rayfield", "name", "Rayfield"), "dropoff", MARKET), passenger);
        assertThat(maps.detailCalls.get() - before).isLessThanOrEqualTo(2);

        Reply same = post("/rides/estimate", Map.of("pickup", MARKET, "dropoff", MARKET), passenger);
        assertThat(same.message()).isEqualTo("Your pickup and drop-off are the same place. Choose where you're going.");
    }
}
