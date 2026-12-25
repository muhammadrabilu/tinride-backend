package com.tinride.commission;

import static org.assertj.core.api.Assertions.assertThat;

import com.tinride.TestSupport;
import com.tinride.ride.RideRepository;
import com.tinride.ride.RideStatus;
import com.tinride.user.DriverProfileRepository;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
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

/**
 * Commission: owed after rides and payments, the automatic flag at the limit, Tin HQ approving payments with a
 * receipt, cash, reversals, and flagging by hand. Each car ride here costs ₦1,102, so ₦143 commission; the limit is
 * set to ₦200 so two rides reach it (and put back after each test).
 */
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
class CommissionTest {

    private static final AtomicInteger NEXT = new AtomicInteger(7000);
    private static final Map<String, Object> MARKET = Map.of("id", "gp_market", "name", "Jos Main Market");
    private static final Map<String, Object> TERMINUS = Map.of("id", "gp_terminus", "name", "Terminus");
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired TestSupport.CapturedCodes codes;
    @Autowired TestSupport.TestClock clock;
    @Autowired TestSupport.FakePush push;
    @Autowired RideRepository rides;
    @Autowired DriverProfileRepository drivers;
    @Autowired TransactionTemplate tx;
    private String adminToken;

    @BeforeEach
    void clean() throws Exception {
        tx.executeWithoutResult(s -> {
            rides.findAll().stream().filter(r -> RideStatus.ACTIVE.contains(r.getStatus())).forEach(r -> {
                r.setStatus(RideStatus.CANCELLED);
                r.clearOffer();
            });
            drivers.findAll().forEach(d -> d.setOnline(false));
        });
        clock.advance(Duration.ofMinutes(5));
        adminToken = null;
        assertThat(put("/admin/fares", Map.of("commissionLimit", 200), admin()).status()).isEqualTo(200);
    }

    @AfterEach
    void putTheLimitBack() throws Exception {
        put("/admin/fares", Map.of("commissionLimit", 5000), admin());
    }

    @Test
    void reachingTheLimitFlagsTheDriverByItselfAndAPaymentClearsIt() throws Exception {
        Driver d = driver();
        ride(d);
        JsonNode after1 = get("/driver/commission", d.token()).data();
        assertThat(after1.get("owed").asLong()).isEqualTo(143);
        assertThat(after1.get("flagged").asBoolean()).isFalse();
        assertThat(after1.get("recent").get(0).get("title").asString()).isEqualTo("Jos Main Market ride");
        assertThat(after1.get("recent").get(0).get("commission").asLong()).isEqualTo(143);

        // The second ride reaches ₦200: flagged with nobody doing anything, and offline once the trip ended
        ride(d);
        JsonNode summary = get("/driver/summary", d.token()).data();
        assertThat(summary.get("flagged").asBoolean()).isTrue();
        assertThat(summary.get("online").asBoolean()).as("taken offline after the trip").isFalse();
        assertThat(summary.get("commissionOwed").asLong()).isEqualTo(286);
        assertThat(summary.get("flagMessage").asString()).isEqualTo("You owe ₦286 in commission. Pay it and upload the receipt to keep driving.");
        assertThat(push.to(d.push()).getLast().title()).endsWith("You can't take rides for now");

        Reply online = post("/driver/availability", Map.of("online", true), d.token());
        assertThat(online.status()).isEqualTo(403);
        assertThat(online.message()).isEqualTo("You owe ₦286 in commission. Pay it and upload the receipt to keep driving.");

        // Proof of a transfer: waiting for Tin HQ, one at a time, and it doesn't lower what they owe
        Reply sent = upload(d.token(), PNG, 286L);
        assertThat(sent.status()).isEqualTo(200);
        assertThat(sent.data().get("receiptPending").asBoolean()).isTrue();
        assertThat(sent.data().get("owed").asLong()).isEqualTo(286);
        assertThat(upload(d.token(), PNG, 286L).status()).as("one pending at a time").isEqualTo(409);

        JsonNode pending = get("/admin/payments?status=pending", admin()).data().get("items");
        JsonNode payment = find(pending, d.id());
        assertThat(payment.get("claimedAmount").asLong()).isEqualTo(286);
        assertThat(payment.get("driverOwes").asLong()).isEqualTo(286);
        assertThat(payment.get("proofType").asString()).isEqualTo("image/png");
        assertThat(file(payment.get("proofUrl").asString()).getContentAsByteArray()).isEqualTo(PNG);

        // A driver can't approve their own payment
        assertThat(post("/admin/payments/" + payment.get("id").asString() + "/approve", Map.of(), d.token()).status()).isEqualTo(403);

        Reply approved = post("/admin/payments/" + payment.get("id").asString() + "/approve", Map.of(), admin());
        assertThat(approved.status()).isEqualTo(200);
        assertThat(approved.data().get("status").asString()).isEqualTo("APPROVED");
        assertThat(approved.data().get("receiptNumber").asString()).matches("TR-PAY-\\d{6}");
        assertThat(approved.data().get("reviewedBy").asString()).contains("+2349091110001");
        assertThat(post("/admin/payments/" + payment.get("id").asString() + "/approve", Map.of(), admin()).status())
                .as("approved once only").isEqualTo(409);

        JsonNode cleared = get("/driver/commission", d.token()).data();
        assertThat(cleared.get("owed").asLong()).isZero();
        assertThat(cleared.get("flagged").asBoolean()).isFalse();
        assertThat(cleared.get("receiptPending").asBoolean()).isFalse();
        JsonNode receipt = cleared.get("receipts").get(0);
        assertThat(receipt.get("amount").asLong()).isEqualTo(286);
        assertThat(receipt.get("method").asString()).isEqualTo("Bank transfer");
        assertThat(post("/driver/availability", Map.of("online", true), d.token()).status()).isEqualTo(200);

        // The receipt opens without a login by its signed link, as a PDF; a changed link doesn't
        MockHttpServletResponse pdf = file(receipt.get("url").asString());
        assertThat(pdf.getStatus()).isEqualTo(200);
        assertThat(pdf.getContentType()).isEqualTo("application/pdf");
        assertThat(new String(pdf.getContentAsByteArray(), 0, 5)).isEqualTo("%PDF-");
        String other = receipt.get("url").asString().replace(receipt.get("number").asString(), "TR-PAY-000001");
        assertThat(file(other).getStatus()).isEqualTo(403);
        clock.advance(Duration.ofDays(2));
        assertThat(file(receipt.get("url").asString()).getStatus()).as("links last a day").isEqualTo(403);
    }

    @Test
    void aPartPaymentKeepsTheFlagAndARejectionSaysWhy() throws Exception {
        Driver d = driver();
        ride(d);
        ride(d);
        upload(d.token(), PNG, 50L);
        String id = find(get("/admin/payments?status=pending", admin()).data().get("items"), d.id()).get("id").asString();
        // Tin HQ received ₦50 only: still ₦236, over ₦200
        assertThat(post("/admin/payments/" + id + "/approve", Map.of("amount", 50), admin()).status()).isEqualTo(200);
        JsonNode c = get("/driver/commission", d.token()).data();
        assertThat(c.get("owed").asLong()).isEqualTo(236);
        assertThat(c.get("flagged").asBoolean()).isTrue();

        clock.advance(Duration.ofMinutes(1));
        upload(d.token(), PNG, 236L);
        String second = find(get("/admin/payments?status=pending", admin()).data().get("items"), d.id()).get("id").asString();
        assertThat(post("/admin/payments/" + second + "/reject", Map.of("reason", "The money hasn't arrived."), admin()).status()).isEqualTo(200);
        c = get("/driver/commission", d.token()).data();
        assertThat(c.get("rejectedReason").asString()).isEqualTo("The money hasn't arrived.");
        assertThat(c.get("receiptPending").asBoolean()).isFalse();
        assertThat(push.to(d.push()).getLast().body()).isEqualTo("The money hasn't arrived. Tap to send it again.");
    }

    @Test
    void cashAtTheOfficeAndAReversalEachLeaveAReceipt() throws Exception {
        Driver d = driver();
        ride(d);
        ride(d);
        Reply cash = post("/admin/drivers/" + d.id() + "/payments", Map.of("amount", 300, "note", "Paid at the office"), admin());
        assertThat(cash.status()).isEqualTo(200);
        assertThat(cash.data().get("method").asString()).isEqualTo("CASH");
        JsonNode c = get("/driver/commission", d.token()).data();
        assertThat(c.get("owed").asLong()).isZero();
        assertThat(c.get("credit").asLong()).as("paid ahead").isEqualTo(14);
        assertThat(c.get("flagged").asBoolean()).isFalse();

        clock.advance(Duration.ofMinutes(1));
        // A mistake: reversed with a receipt of its own; the old one stays, and owing ₦286 again flags them
        Reply reversed = post("/admin/payments/" + cash.data().get("id").asString() + "/reverse", Map.of("reason", "Counted twice"), admin());
        assertThat(reversed.status()).isEqualTo(200);
        assertThat(reversed.data().get("amount").asLong()).isEqualTo(-300);
        assertThat(post("/admin/payments/" + cash.data().get("id").asString() + "/reverse", Map.of("reason", "Again"), admin()).status())
                .isEqualTo(409);
        c = get("/driver/commission", d.token()).data();
        assertThat(c.get("owed").asLong()).isEqualTo(286);
        assertThat(c.get("flagged").asBoolean()).isTrue();
        assertThat(c.get("receipts")).hasSize(2);

        JsonNode admin = get("/admin/drivers/" + d.id() + "/commission", admin()).data();
        assertThat(admin.get("payments")).hasSize(2);
        assertThat(admin.get("flagHistory").get(0).get("by").asString()).isEqualTo("Tin Ride (automatic)");
        assertThat(admin.get("payments").get(1).get("reversed").asBoolean()).isTrue();
    }

    @Test
    void tinHqCanFlagAndClearByHand() throws Exception {
        Driver d = driver();
        Reply flagged = post("/admin/drivers/" + d.id() + "/flag", Map.of("reason", "Disputed payment"), admin());
        assertThat(flagged.status()).isEqualTo(200);
        assertThat(get("/driver/summary", d.token()).data().get("online").asBoolean()).as("offline at once: no trip").isFalse();
        assertThat(post("/driver/availability", Map.of("online", true), d.token()).status()).isEqualTo(403);

        // Paying doesn't clear a flag Tin HQ set by hand
        post("/admin/drivers/" + d.id() + "/payments", Map.of("amount", 100), admin());
        assertThat(get("/driver/commission", d.token()).data().get("flagged").asBoolean()).isTrue();

        clock.advance(Duration.ofMinutes(1));
        Reply cleared = post("/admin/drivers/" + d.id() + "/unflag", Map.of("reason", "Sorted out"), admin());
        assertThat(cleared.data().get("flagged").asBoolean()).isFalse();
        assertThat(cleared.data().get("flagHistory").get(0).get("reason").asString()).isEqualTo("Sorted out");
        assertThat(post("/driver/availability", Map.of("online", true), d.token()).status()).isEqualTo(200);

        Reply list = get("/admin/drivers?status=flagged", admin());
        assertThat(list.status()).isEqualTo(200);
    }

    @Test
    void aLowerLimitFlagsDriversAtOnceAndAHigherOneClearsThem() throws Exception {
        Driver d = driver();
        ride(d);
        assertThat(get("/driver/commission", d.token()).data().get("flagged").asBoolean()).isFalse();
        put("/admin/fares", Map.of("commissionLimit", 100), admin());
        assertThat(get("/driver/commission", d.token()).data().get("flagged").asBoolean()).isTrue();
        assertThat(get("/admin/overview", admin()).data().get("driversFlagged").asLong()).isPositive();
        put("/admin/fares", Map.of("commissionLimit", 5000), admin());
        assertThat(get("/driver/commission", d.token()).data().get("flagged").asBoolean()).isFalse();
    }

    @Test
    void earningsForTheWeek() throws Exception {
        Driver d = driver();
        ride(d);
        JsonNode week = get("/driver/earnings?period=week", d.token()).data();
        assertThat(week.get("faresCollected").asLong()).isEqualTo(1102);
        assertThat(week.get("commission").asLong()).isEqualTo(143);
        assertThat(week.get("kept").asLong()).isEqualTo(959);
        assertThat(week.get("jobs").asInt()).isEqualTo(1);
        assertThat(week.get("days")).hasSize(7);
        assertThat(week.get("days").get(0).get("label").asString()).isEqualTo("Mon");
        assertThat(get("/driver/earnings?period=today", d.token()).data().get("kept").asLong()).isEqualTo(959);
        assertThat(get("/driver/earnings?period=year", d.token()).status()).isEqualTo(400);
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

    /** Approved, online in a car, with a push token. */
    private Driver driver() throws Exception {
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
        post("/driver/location", Map.of("lat", 9.9240, "lng", 8.8895), token);
        return new Driver(id, token, pushToken);
    }

    /** A passenger books and [d] drives the whole trip. */
    private void ride(Driver d) throws Exception {
        String phone = phone();
        post("/auth/register", Map.of("name", "Amina Musa", "phoneNumber", phone, "state", "Plateau", "localGovernment", "Jos North"), null);
        String passenger = post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "p-" + phone), null)
                .data().get("token").asString();
        Map<String, Object> body = new HashMap<>(Map.of("pickup", TERMINUS, "dropoff", MARKET, "vehicle", "CAR", "goAndCome", false));
        body.put("quotedFare", 1102);
        Reply booked = post("/rides", body, passenger);
        assertThat(booked.status()).as(booked.body().toString()).isEqualTo(200);
        String rideId = booked.data().get("id").asString();
        assertThat(get("/driver/requests/next", d.token()).data().get("id").asString()).isEqualTo(rideId);
        assertThat(post("/driver/requests/" + rideId + "/accept", null, d.token()).status()).isEqualTo(200);
        post("/driver/trip/" + rideId + "/arrived", null, d.token());
        post("/driver/trip/" + rideId + "/start", Map.of("pin", booked.data().get("pin").asString()), d.token());
        assertThat(post("/driver/trip/" + rideId + "/complete", null, d.token()).status()).isEqualTo(200);
    }
}
