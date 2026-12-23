package com.tinride;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123")
@Import(TestSupport.class)
class TinrideApplicationTests {

    @Test
    void contextLoads() {
    }
}
