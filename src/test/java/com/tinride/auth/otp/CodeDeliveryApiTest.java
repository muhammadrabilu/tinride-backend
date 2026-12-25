package com.tinride.auth.otp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.tinride.TestSupport;
import com.tinride.auth.OtpChannel;
import com.tinride.auth.otp.OtpDeliveryException.Kind;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** /auth/register through the real OtpRouter, with a provider the test makes fail. */
@SpringBootTest(properties = {
        "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123",
        "tinride.otp.sms=scripted",
        "tinride.otp.whatsapp=scripted",
})
@AutoConfigureMockMvc
@Import(CodeDeliveryApiTest.Setup.class)
@ActiveProfiles("test")
class CodeDeliveryApiTest {

    /** Delivers unless told to fail, per channel. */
    static class Scripted implements OtpProvider {
        volatile Kind smsFails;
        volatile Kind whatsappFails;

        @Override public String name() { return "scripted"; }
        @Override public Set<OtpChannel> channels() { return Set.of(OtpChannel.SMS, OtpChannel.WHATSAPP); }

        @Override
        public DeliveryReceipt send(String phoneNumber, String code, OtpChannel channel) {
            Kind fail = channel == OtpChannel.SMS ? smsFails : whatsappFails;
            if (fail != null) throw new OtpDeliveryException(fail, "scripted");
            return new DeliveryReceipt(name(), "ref");
        }
    }

    // Not TestSupport: its CapturedCodes would stand in for the router
    @TestConfiguration(proxyBeanMethods = false)
    static class Setup {
        @Bean @ServiceConnection PostgreSQLContainer postgres() { return new PostgreSQLContainer("postgres:17-alpine"); }
        @Bean @Primary TestSupport.TestClock testClock() { return new TestSupport.TestClock(); }
        @Bean @Primary TestSupport.FakePush fakePush() { return new TestSupport.FakePush(); }
        @Bean Scripted scripted() { return new Scripted(); }
    }

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired Scripted provider;

    record Reply(int status, JsonNode body) {
        String message() { return body.path("message").asString(); }
    }

    private Reply register(String phone, String channel) throws Exception {
        MockHttpServletRequestBuilder request = post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("role", "passenger", "name", "Ahmed Danladi", "phoneNumber", phone,
                        "state", "Plateau", "localGovernment", "Jos North", "channel", channel)));
        MockHttpServletResponse r = mvc.perform(request).andReturn().getResponse();
        return new Reply(r.getStatus(), json.readTree(r.getContentAsString()));
    }

    @Test
    void whatsappThatFailsGoesBySmsAndTheAppIsTold() throws Exception {
        provider.whatsappFails = Kind.REJECTED;
        provider.smsFails = null;

        Reply r = register("0803 111 0001", "WHATSAPP");

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("data").path("sentBy").asString()).isEqualTo("SMS");
        assertThat(r.message()).isEqualTo("WhatsApp didn't work for this number, so we sent your code by SMS instead.");
    }

    @Test
    void aCodeThatCouldNotBeSentDoesNotCountAgainstTheLimits() throws Exception {
        provider.whatsappFails = Kind.RETRYABLE;
        provider.smsFails = Kind.RETRYABLE;

        Reply failed = register("0803 111 0002", "SMS");
        assertThat(failed.status()).isEqualTo(503);
        assertThat(failed.message()).isEqualTo("We couldn't send your code. Try again in a minute.");

        // Straight away, no "we sent you a code a moment ago"
        provider.smsFails = null;
        Reply sent = register("0803 111 0002", "SMS");
        assertThat(sent.status()).isEqualTo(200);
        assertThat(sent.body().path("data").path("sentBy").asString()).isEqualTo("SMS");
        assertThat(sent.message()).isEqualTo("We sent your code by SMS.");
    }
}
