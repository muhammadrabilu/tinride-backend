package com.tinride.auth.otp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import com.tinride.auth.AuthProperties;
import com.tinride.auth.OtpChannel;
import com.tinride.auth.otp.OtpDeliveryException.Kind;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sendchamp's verification API, played by a local server: what we send, and how each reply is read. */
class SendchampProviderTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private volatile int replyStatus = 200;
    private volatile String replyBody = "";
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/verification/create", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] out = replyBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(replyStatus, out.length == 0 ? -1 : out.length);
            if (out.length > 0) exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private SendchampProvider provider(String smsSender, String whatsappSender) {
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1";
        AuthProperties auth = new AuthProperties("x".repeat(32), Duration.ofMinutes(15), Duration.ofDays(30), Duration.ofMinutes(5),
                Duration.ofSeconds(60), 5, 5, null, null);
        return new SendchampProvider(new SendchampProperties("live-key", base, smsSender, whatsappSender), auth);
    }

    private void reply(int status, String body) {
        replyStatus = status;
        replyBody = body;
    }

    @Test
    void sendsOurOwnCodeWithTheDefaultSender() {
        reply(200, """
                {"code":200,"data":{"reference":"MN-OTP-1","token":"482913","status":"sent"},"message":"Success","status":"success"}""");

        DeliveryReceipt receipt = provider(null, null).send("+2348031234567", "482913", OtpChannel.SMS);

        assertThat(receipt).isEqualTo(new DeliveryReceipt("sendchamp", "MN-OTP-1"));
        assertThat(authorization.get()).isEqualTo("Bearer live-key");
        JsonNode sent = json.readTree(requestBody.get());
        assertThat(sent.path("channel").asString()).isEqualTo("sms");
        assertThat(sent.path("customer_mobile_number").asString()).isEqualTo("2348031234567");
        assertThat(sent.path("token").asString()).isEqualTo("482913");
        assertThat(sent.path("token_type").asString()).isEqualTo("numeric");
        assertThat(sent.path("token_length").asInt()).isEqualTo(6);
        assertThat(sent.path("expiration_time").asInt()).isEqualTo(5);
        assertThat(sent.path("meta_data").path("first_name").asString()).isNotBlank();
        // No sender: Sendchamp uses the account's default
        assertThat(sent.has("sender")).isFalse();
    }

    @Test
    void whatsappUsesItsOwnSenderOnceSet() {
        reply(200, """
                {"data":{"reference":"MN-OTP-2"},"status":"success"}""");

        provider("TinRide", "2348120000000").send("+2348031234567", "482913", OtpChannel.WHATSAPP);

        JsonNode sent = json.readTree(requestBody.get());
        assertThat(sent.path("channel").asString()).isEqualTo("whatsapp");
        assertThat(sent.path("sender").asString()).isEqualTo("2348120000000");
    }

    @Test
    void eachFailureIsSortedForTheRouter() {
        SendchampProvider p = provider(null, null);
        record Case(int status, String body, Kind kind) {
        }
        for (Case c : new Case[] {
                new Case(401, "{\"message\":\"Token is invalid\",\"status\":\"error\"}", Kind.MISCONFIGURED),
                new Case(403, "{\"code\":403,\"error\":\"insufficient funds\",\"status\":\"error\"}", Kind.OUT_OF_FUNDS),
                new Case(403, "{\"message\":\"Forbidden\",\"status\":\"error\"}", Kind.MISCONFIGURED),
                new Case(400, "{\"message\":\"Invalid phone number\",\"status\":\"failed\"}", Kind.REJECTED),
                new Case(429, "", Kind.RETRYABLE),
                new Case(500, "<html>oops</html>", Kind.RETRYABLE),
                new Case(200, "{\"status\":\"failed\",\"message\":\"Could not send\"}", Kind.RETRYABLE),
        }) {
            reply(c.status(), c.body());
            assertThatThrownBy(() -> p.send("+2348031234567", "482913", OtpChannel.SMS))
                    .as("HTTP %d %s", c.status(), c.body())
                    .isInstanceOfSatisfying(OtpDeliveryException.class, e -> assertThat(e.kind()).isEqualTo(c.kind()));
        }
    }

    @Test
    void anUnreachableSendchampCanBeRetriedElsewhere() {
        SendchampProvider p = provider(null, null);
        server.stop(0);
        assertThatThrownBy(() -> p.send("+2348031234567", "482913", OtpChannel.SMS))
                .isInstanceOfSatisfying(OtpDeliveryException.class, e -> assertThat(e.kind()).isEqualTo(Kind.RETRYABLE));
    }

    @Test
    void itNeedsItsKey() {
        assertThat(new SendchampProvider(new SendchampProperties("", null, null, null), new AuthProperties("x".repeat(32),
                Duration.ofMinutes(15), Duration.ofDays(30), Duration.ofMinutes(5), Duration.ofSeconds(60), 5, 5, null, null))
                .missingSetting()).isEqualTo("SENDCHAMP_API_KEY");
    }
}
