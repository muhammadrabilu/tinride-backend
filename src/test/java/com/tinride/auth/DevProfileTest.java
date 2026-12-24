package com.tinride.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.tinride.TestSupport;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The dev profile: nothing is sent, and 123456 logs in. */
@SpringBootTest(properties = "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123")
@AutoConfigureMockMvc
@Import(TestSupport.class)
@ActiveProfiles("dev")
class DevProfileTest {

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired TestSupport.CapturedCodes sent;

    private JsonNode post(String path, Map<String, ?> body) throws Exception {
        String reply = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn().getResponse().getContentAsString();
        return json.readTree(reply);
    }

    @Test
    void codeIs123456AndNothingIsSent() throws Exception {
        String phone = "+2349077770001";
        assertThat(post("/auth/register", Map.of("name", "Dev Tester", "phoneNumber", phone, "state", "Plateau",
                "localGovernment", "Jos North")).get("status").asInt()).isEqualTo(200);
        assertThat(sent.lastFor(phone)).as("no code sent").isNull();

        JsonNode wrong = post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", "654321", "deviceID", "d"));
        assertThat(wrong.get("status").asInt()).isEqualTo(400);
        JsonNode ok = post("/auth/validate-otp", Map.of("phoneNumber", phone, "otp", "123456", "deviceID", "d"));
        assertThat(ok.get("status").asInt()).isEqualTo(200);
        assertThat(ok.get("data").get("token").asString()).isNotBlank();
    }
}
