package com.tinride;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123")
@Import(TestSupport.class)
// Real codes (captured by TestSupport), not the dev profile's fixed one
@ActiveProfiles("test")
class TinrideApplicationTests {

    @Test
    void contextLoads() {
    }
}
