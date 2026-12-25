package com.tinride.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.tinride.TestSupport;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The /auth endpoints as the phone app calls them (docs/api/auth.md in the app repo). */
@SpringBootTest(properties = {
        "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123",
        "tinride.auth.admin-phone=0909 000 0001",
})
@AutoConfigureMockMvc
@Import(TestSupport.class)
// Real codes (captured by TestSupport), not the dev profile's fixed one
@ActiveProfiles("test")
class AuthApiTest {

    private static final AtomicInteger NEXT = new AtomicInteger(1000);

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired TestSupport.CapturedCodes codes;
    @Autowired TestSupport.TestClock clock;

    /** A number no other test uses, so the per-number limits don't interfere. */
    private static String newPhone() {
        return "0803 000 " + NEXT.getAndIncrement();
    }

    private static String full(String phone) {
        return "+234" + phone.replace(" ", "").substring(1);
    }

    record Reply(int status, JsonNode body, MockHttpServletResponse raw) {
        String message() { return body.get("message").asString(); }
        JsonNode data() { return body.get("data"); }
    }

    private Reply call(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse r = mvc.perform(request).andReturn().getResponse();
        return new Reply(r.getStatus(), json.readTree(r.getContentAsString()), r);
    }

    private Reply postJson(String path, Map<String, ?> body) throws Exception {
        return call(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private Reply postJson(String path, Map<String, ?> body, String token) throws Exception {
        return call(post(path).contentType(MediaType.APPLICATION_JSON).header("Authorization", "Bearer " + token)
                .content(json.writeValueAsString(body)));
    }

    private Reply me(String token) throws Exception {
        return call(get("/users/me").header("Authorization", "Bearer " + token));
    }

    private Reply registerPassenger(String phone) throws Exception {
        return postJson("/auth/register", Map.of("role", "passenger", "name", "Ahmed Danladi", "phoneNumber", phone,
                "state", "Plateau", "localGovernment", "Jos North", "channel", "SMS"));
    }

    private Reply verify(String phone, String device) throws Exception {
        return postJson("/auth/validate-otp", Map.of("phoneNumber", full(phone), "otp", codes.lastFor(full(phone)), "deviceID", device));
    }

    /** A verified passenger, logged in on [device]: returns the token reply. */
    private Reply signedUpPassenger(String phone, String device) throws Exception {
        assertThat(registerPassenger(phone).status()).isEqualTo(200);
        return verify(phone, device);
    }

    @Test
    void passengerSignsUpVerifiesAndUsesTheToken() throws Exception {
        String phone = newPhone();
        Reply sent = registerPassenger(phone);
        assertThat(sent.status()).isEqualTo(200);
        assertThat(sent.body().get("status").asInt()).isEqualTo(200);
        assertThat(sent.data().get("resentCount").asLong()).isEqualTo(60_000);

        Reply login = verify(phone, "device-a");
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.data().get("token").asString()).isNotBlank();
        assertThat(login.data().get("refreshToken").asString()).isNotBlank();
        JsonNode user = login.data().get("user");
        assertThat(user.get("role").asString()).isEqualTo("passenger");
        assertThat(user.get("phoneNumber").asString()).isEqualTo(full(phone));
        assertThat(user.get("name").asString()).isEqualTo("Ahmed Danladi");
        assertThat(user.get("localGovernment").asString()).isEqualTo("Jos North");

        Reply mine = me(login.data().get("token").asString());
        assertThat(mine.status()).isEqualTo(200);
        assertThat(mine.data().get("id").asString()).isEqualTo(user.get("id").asString());
    }

    @Test
    void signingUpAgainWithAVerifiedNumberIsRefused() throws Exception {
        String phone = newPhone();
        signedUpPassenger(phone, "d");
        clock.advance(Duration.ofMinutes(2));
        Reply again = registerPassenger(phone);
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.message()).isEqualTo("This number already has a Tin Ride account. Log in instead.");
    }

    @Test
    void anUnverifiedSignUpCanBeStartedAgainAsAnotherRole() throws Exception {
        String phone = newPhone();
        registerPassenger(phone);
        clock.advance(Duration.ofMinutes(2));
        Reply driver = postJson("/auth/register", Map.of("role", "driver", "firstName", "Ibrahim", "lastName", "Yakubu",
                "dateOfBirth", "1990-05-14", "gender", "MALE", "phoneNumber", full(phone), "channel", "WHATSAPP"));
        assertThat(driver.status()).isEqualTo(200);
        assertThat(driver.message()).isEqualTo("We sent your code by WhatsApp.");
        assertThat(verify(phone, "d").data().get("user").get("role").asString()).isEqualTo("driver");
    }

    @Test
    void driverAndParkSignUp() throws Exception {
        String driverPhone = newPhone();
        Reply driver = postJson("/auth/register", Map.of("role", "driver", "firstName", "Ibrahim", "lastName", "Yakubu",
                "dateOfBirth", "1990-05-14", "gender", "MALE", "phoneNumber", driverPhone, "channel", "SMS"));
        assertThat(driver.status()).isEqualTo(200);
        JsonNode driverUser = verify(driverPhone, "d").data().get("user");
        assertThat(driverUser.get("role").asString()).isEqualTo("driver");
        assertThat(driverUser.get("name").asString()).isEqualTo("Ibrahim Yakubu");

        String parkPhone = newPhone();
        Reply park = postJson("/auth/register", Map.of("role", "park", "parkName", "Terminus Motor Park",
                "ownerName", "Musa Bello", "phoneNumber", parkPhone, "city", "Jos", "address", "Terminus, Jos",
                "vehicles", 12, "routes", java.util.List.of("Jos – Abuja", "Jos – Kaduna")));
        assertThat(park.status()).isEqualTo(200);
        JsonNode parkUser = verify(parkPhone, "d").data().get("user");
        assertThat(parkUser.get("role").asString()).isEqualTo("park");
        assertThat(parkUser.get("name").asString()).isEqualTo("Musa Bello");
    }

    @Test
    void signUpSaysWhatIsMissing() throws Exception {
        assertThat(postJson("/auth/register", Map.of("role", "passenger", "phoneNumber", newPhone())).message())
                .isEqualTo("Enter your full name.");
        assertThat(postJson("/auth/register", Map.of("role", "driver", "firstName", "A", "lastName", "B",
                "dateOfBirth", "1990-05-14", "phoneNumber", newPhone())).message()).isEqualTo("Choose your gender.");
        assertThat(postJson("/auth/register", Map.of("role", "park", "parkName", "P", "ownerName", "O", "address", "A",
                "vehicles", 3, "phoneNumber", newPhone())).message()).isEqualTo("Choose the routes you run.");
        Reply admin = postJson("/auth/register", Map.of("role", "admin", "phoneNumber", newPhone()));
        assertThat(admin.status()).isEqualTo(400);
        Reply unknownRole = postJson("/auth/register", Map.of("role", "rider", "phoneNumber", newPhone()));
        assertThat(unknownRole.message()).isEqualTo("Choose passenger, driver or park.");
    }

    /** Older app builds left the role out of driver and park sign-ups. */
    @Test
    void signUpWithoutARoleGoesByItsFields() throws Exception {
        String driverPhone = newPhone();
        Reply driver = postJson("/auth/register", Map.of("firstName", "Ibrahim", "lastName", "Yakubu",
                "dateOfBirth", "1990-05-14", "gender", "MALE", "phoneNumber", driverPhone, "channel", "SMS"));
        assertThat(driver.status()).isEqualTo(200);
        assertThat(verify(driverPhone, "d").data().get("user").get("role").asString()).isEqualTo("driver");

        String parkPhone = newPhone();
        Reply park = postJson("/auth/register", Map.of("parkName", "Terminus Motor Park", "ownerName", "Musa Bello",
                "phoneNumber", parkPhone, "city", "Jos", "address", "Terminus, Jos", "vehicles", 12,
                "routes", java.util.List.of("Jos – Abuja")));
        assertThat(park.status()).isEqualTo(200);
        assertThat(verify(parkPhone, "d").data().get("user").get("role").asString()).isEqualTo("park");
    }

    @Test
    void signUpWithoutARoleIsAPassenger() throws Exception {
        String phone = newPhone();
        Reply sent = postJson("/auth/register", Map.of("name", "Halima Ali", "phoneNumber", phone,
                "state", "Plateau", "localGovernment", "Jos South"));
        assertThat(sent.status()).isEqualTo(200);
        assertThat(verify(phone, "d").data().get("user").get("role").asString()).isEqualTo("passenger");
    }

    @Test
    void onlyNigerianMobileNumbers() throws Exception {
        for (String bad : new String[]{"0603 123 4567", "0803 123 456", "+44 7700 900123"}) {
            Reply r = postJson("/auth/login", Map.of("phoneNumber", bad));
            assertThat(r.status()).isEqualTo(400);
            assertThat(r.message()).startsWith("Enter a Nigerian mobile number.");
        }
    }

    @Test
    void loginNeedsAnAccountAndReturnsItsRole() throws Exception {
        Reply unknown = postJson("/auth/login", Map.of("phoneNumber", newPhone(), "channel", "SMS"));
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.message()).isEqualTo("There's no Tin Ride account for this number. Sign up first.");

        // A driver logs in with only the number; the role in the reply picks the home screen
        String phone = newPhone();
        postJson("/auth/register", Map.of("role", "driver", "firstName", "Ibrahim", "lastName", "Yakubu",
                "dateOfBirth", "1990-05-14", "gender", "MALE", "phoneNumber", phone));
        verify(phone, "d");
        clock.advance(Duration.ofMinutes(2));
        Reply sent = postJson("/auth/login", Map.of("phoneNumber", phone, "channel", "SMS"));
        assertThat(sent.status()).isEqualTo(200);
        assertThat(verify(phone, "d").data().get("user").get("role").asString()).isEqualTo("driver");

        // An older app build still sends the role it showed on Login: ignored, the account's own role comes back
        clock.advance(Duration.ofMinutes(2));
        Reply oldApp = postJson("/auth/login", Map.of("phoneNumber", phone, "channel", "SMS", "role", "passenger"));
        assertThat(oldApp.status()).isEqualTo(200);
        assertThat(verify(phone, "d").data().get("user").get("role").asString()).isEqualTo("driver");
    }

    @Test
    void adminFromSettingsLogsIn() throws Exception {
        Reply sent = postJson("/auth/login", Map.of("phoneNumber", "09090000001"));
        assertThat(sent.status()).isEqualTo(200);
        Reply login = postJson("/auth/validate-otp", Map.of("phoneNumber", "+2349090000001",
                "otp", codes.lastFor("+2349090000001"), "deviceID", "desk"));
        assertThat(login.data().get("user").get("role").asString()).isEqualTo("admin");
    }

    @Test
    void codesAreRateLimited() throws Exception {
        String phone = newPhone();
        registerPassenger(phone);
        Reply tooSoon = postJson("/auth/login", Map.of("phoneNumber", phone));
        assertThat(tooSoon.status()).isEqualTo(429);
        assertThat(tooSoon.message()).isEqualTo("We sent you a code a moment ago. Try again in a minute.");

        // Five codes an hour: four more after the first, then refused
        for (int i = 0; i < 4; i++) {
            clock.advance(Duration.ofSeconds(61));
            assertThat(postJson("/auth/login", Map.of("phoneNumber", phone)).status()).isEqualTo(200);
        }
        clock.advance(Duration.ofSeconds(61));
        Reply hourly = postJson("/auth/login", Map.of("phoneNumber", phone));
        assertThat(hourly.status()).isEqualTo(429);
        assertThat(hourly.message()).isEqualTo("Too many codes requested. Try again in 55 minutes.");
    }

    @Test
    void wrongCodesUseUpTriesAndExpiredCodesFail() throws Exception {
        String phone = newPhone();
        registerPassenger(phone);
        String right = codes.lastFor(full(phone));
        String wrong = right.equals("000000") ? "111111" : "000000";

        Reply first = postJson("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", wrong));
        assertThat(first.status()).isEqualTo(400);
        assertThat(first.message()).isEqualTo("That code isn't right. You have 4 tries left.");
        for (int i = 0; i < 4; i++) postJson("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", wrong));
        Reply dead = postJson("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", right));
        assertThat(dead.message()).isEqualTo("Too many wrong tries. Send a new code.");

        clock.advance(Duration.ofMinutes(2));
        postJson("/auth/login", Map.of("phoneNumber", phone));
        clock.advance(Duration.ofMinutes(6));
        Reply expired = verify(phone, "d");
        assertThat(expired.message()).isEqualTo("This code has expired. Send a new code.");
    }

    /** Stateless tokens: the access token is checked by signature and expiry, the refresh token at /auth/refresh. */
    @Test
    void refreshThenLogout() throws Exception {
        String phone = newPhone();
        Reply login = signedUpPassenger(phone, "d");
        String refresh = login.data().get("refreshToken").asString();

        clock.advance(Duration.ofMinutes(20));
        assertThat(me(login.data().get("token").asString()).status()).as("access expired").isEqualTo(401);
        Reply renewed = postJson("/auth/refresh", Map.of("token", refresh));
        assertThat(renewed.status()).isEqualTo(200);
        assertThat(renewed.data().has("refreshToken")).as("refresh tokens aren't extended").isFalse();
        String token = renewed.data().get("token").asString();
        assertThat(me(token).status()).isEqualTo(200);

        // An expired access token sent along with the refresh doesn't get in the way
        assertThat(postJson("/auth/refresh", Map.of("token", refresh), login.data().get("token").asString()).status())
                .isEqualTo(200);
        // One token type can't stand in for the other
        assertThat(me(refresh).status()).as("a refresh token isn't an access token").isEqualTo(401);
        assertThat(postJson("/auth/refresh", Map.of("token", token)).status()).as("nor the reverse").isEqualTo(401);

        assertThat(postJson("/auth/logout", Map.of(), token).status()).isEqualTo(200);
        Reply afterLogout = postJson("/auth/refresh", Map.of("token", refresh));
        assertThat(afterLogout.status()).as("logout stops the refresh token").isEqualTo(401);
        assertThat(afterLogout.raw().getHeader(SessionReplacedException.HEADER)).isNull();
    }

    @Test
    void aRefreshTokenEndsThirtyDaysAfterLogin() throws Exception {
        String phone = newPhone();
        String refresh = signedUpPassenger(phone, "d").data().get("refreshToken").asString();
        clock.advance(Duration.ofDays(29));
        assertThat(postJson("/auth/refresh", Map.of("token", refresh)).status()).isEqualTo(200);
        // (expiry allows a minute of clock drift between servers)
        clock.advance(Duration.ofDays(1).plusMinutes(5));
        Reply expired = postJson("/auth/refresh", Map.of("token", refresh));
        assertThat(expired.status()).isEqualTo(401);
        assertThat(expired.message()).isEqualTo("Your session has ended. Log in again to continue.");
    }

    @Test
    void loggingInOnAnotherPhoneRetiresTheFirstAtItsNextRefresh() throws Exception {
        String phone = newPhone();
        Reply first = signedUpPassenger(phone, "phone-1");
        clock.advance(Duration.ofMinutes(2));
        postJson("/auth/login", Map.of("phoneNumber", phone));
        Reply second = verify(phone, "phone-2");

        Reply oldRefresh = postJson("/auth/refresh", Map.of("token", first.data().get("refreshToken").asString()));
        assertThat(oldRefresh.status()).isEqualTo(401);
        assertThat(oldRefresh.raw().getHeader(SessionReplacedException.HEADER)).isEqualTo("1");
        assertThat(oldRefresh.message()).isEqualTo(SessionReplacedException.MESSAGE);

        assertThat(me(second.data().get("token").asString()).status()).isEqualTo(200);
        assertThat(postJson("/auth/refresh", Map.of("token", second.data().get("refreshToken").asString())).status()).isEqualTo(200);
    }

    @Test
    void loggingInAgainOnTheSamePhoneKeepsItsTokens() throws Exception {
        String phone = newPhone();
        Reply first = signedUpPassenger(phone, "phone-1");
        clock.advance(Duration.ofMinutes(2));
        postJson("/auth/login", Map.of("phoneNumber", phone));
        verify(phone, "phone-1");
        assertThat(postJson("/auth/refresh", Map.of("token", first.data().get("refreshToken").asString())).status()).isEqualTo(200);
    }

    @Test
    void protectedPagesNeedAToken() throws Exception {
        Reply none = call(get("/users/me"));
        assertThat(none.status()).isEqualTo(401);
        assertThat(none.body().get("status").asInt()).isEqualTo(401);
        assertThat(call(get("/users/me").header("Authorization", "Bearer not-a-token")).status()).isEqualTo(401);
    }
}
