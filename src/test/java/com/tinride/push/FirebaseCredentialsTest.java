package com.tinride.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FIREBASE_CREDENTIALS as base64, as JSON, or as a file path. */
class FirebaseCredentialsTest {

    private static final String JSON = "{\"type\":\"service_account\",\"project_id\":\"tinride-9ae8f\"}";

    @Test
    void base64() throws Exception {
        String b64 = Base64.getEncoder().encodeToString(JSON.getBytes(StandardCharsets.UTF_8));
        assertThat(new String(FirebasePushSender.credentialsJson(b64), StandardCharsets.UTF_8)).isEqualTo(JSON);
        // Wrapped at 76 columns (base64 without -w0), with spaces around: still read
        String wrapped = Base64.getMimeEncoder().encodeToString(JSON.getBytes(StandardCharsets.UTF_8));
        assertThat(new String(FirebasePushSender.credentialsJson("  " + wrapped + "\n"), StandardCharsets.UTF_8)).isEqualTo(JSON);
    }

    @Test
    void jsonAndFile(@TempDir Path dir) throws Exception {
        assertThat(new String(FirebasePushSender.credentialsJson(JSON), StandardCharsets.UTF_8)).isEqualTo(JSON);
        Path file = Files.writeString(dir.resolve("key.json"), JSON);
        assertThat(new String(FirebasePushSender.credentialsJson(file.toString()), StandardCharsets.UTF_8)).isEqualTo(JSON);
    }

    @Test
    void anythingElseIsRefused() {
        assertThatThrownBy(() -> FirebasePushSender.credentialsJson("not-a-key")).isInstanceOf(IOException.class);
        String notJson = Base64.getEncoder().encodeToString("hello".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> FirebasePushSender.credentialsJson(notJson)).isInstanceOf(IOException.class);
    }
}
