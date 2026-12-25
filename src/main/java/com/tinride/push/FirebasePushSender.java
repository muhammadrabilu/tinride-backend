package com.tinride.push;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.ApnsConfig;
import com.google.firebase.messaging.Aps;
import com.google.firebase.messaging.ApsAlert;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Firebase Cloud Messaging. Android gets data-only messages (the app builds the notification on its own channels, so
 * requests ring even when the app is open); iOS gets an APNs alert with sound, shown by the system.
 */
@Component
public class FirebasePushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(FirebasePushSender.class);

    private final FirebaseMessaging messaging;

    public FirebasePushSender(PushProperties properties) {
        this.messaging = properties.enabled() ? start(properties.firebaseCredentials()) : null;
        if (messaging == null) log.warn("FIREBASE_CREDENTIALS is not set: no push notifications are sent.");
    }

    /**
     * The service-account JSON from FIREBASE_CREDENTIALS: the JSON itself, its base64 (one line, easiest in .env and
     * Docker: base64 -i key.json | tr -d '\\n'), or a path to the file.
     */
    static byte[] credentialsJson(String credentials) throws IOException {
        String c = credentials.trim();
        if (c.startsWith("{")) return c.getBytes(StandardCharsets.UTF_8);
        java.nio.file.Path path = java.nio.file.Path.of(c.replace("~", System.getProperty("user.home")));
        if (c.length() < 1024 && java.nio.file.Files.isRegularFile(path)) return java.nio.file.Files.readAllBytes(path);
        try {
            byte[] decoded = java.util.Base64.getMimeDecoder().decode(c);
            String json = new String(decoded, StandardCharsets.UTF_8).trim();
            if (json.startsWith("{")) return json.getBytes(StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            // Not base64: reported below
        }
        throw new IOException("not JSON, base64 JSON, or an existing file");
    }

    /** For the app only (it logs out): data on Android; a background push on iOS, nothing shown. */
    private static Message silent(String token, PushMessage m) {
        return Message.builder()
                .setToken(token)
                .putAllData(m.data())
                .setAndroidConfig(AndroidConfig.builder().setPriority(AndroidConfig.Priority.HIGH).build())
                .setApnsConfig(ApnsConfig.builder()
                        .putHeader("apns-push-type", "background")
                        .putHeader("apns-priority", "5")
                        .setAps(Aps.builder().setContentAvailable(true).build())
                        .build())
                .build();
    }

    private static FirebaseMessaging start(String credentials) {
        try (InputStream in = new ByteArrayInputStream(credentialsJson(credentials))) {
            FirebaseOptions options = FirebaseOptions.builder().setCredentials(GoogleCredentials.fromStream(in)).build();
            FirebaseApp app = FirebaseApp.getApps().stream().filter(a -> a.getName().equals("tinride")).findFirst()
                    .orElseGet(() -> FirebaseApp.initializeApp(options, "tinride"));
            return FirebaseMessaging.getInstance(app);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("FIREBASE_CREDENTIALS couldn't be read (" + e.getMessage() + "): give the "
                    + "service-account key from Firebase (Project settings → Service accounts) as base64, as JSON, or as a "
                    + "path to the file.", e);
        }
    }

    @Override
    public Result send(String token, PushMessage m) {
        if (messaging == null) return Result.OFF;
        Message message = m.silent() ? silent(token, m) : Message.builder()
                .setToken(token)
                .putAllData(m.data())
                .putData("title", m.title())
                .putData("body", m.body())
                .putData("channel", m.urgent() ? PushMessage.REQUESTS_CHANNEL : PushMessage.TRIP_CHANNEL)
                .setAndroidConfig(AndroidConfig.builder()
                        .setPriority(m.urgent() ? AndroidConfig.Priority.HIGH : AndroidConfig.Priority.NORMAL)
                        // A request is useless after its 20 s
                        .setTtl(m.urgent() ? 20_000 : 3_600_000)
                        .build())
                .setApnsConfig(ApnsConfig.builder()
                        .putHeader("apns-priority", m.urgent() ? "10" : "5")
                        .setAps(Aps.builder()
                                .setAlert(ApsAlert.builder().setTitle(m.title()).setBody(m.body()).build())
                                .setSound("default")
                                .build())
                        .build())
                .build();
        try {
            messaging.send(message);
            return Result.SENT;
        } catch (FirebaseMessagingException e) {
            if (e.getMessagingErrorCode() == MessagingErrorCode.UNREGISTERED || e.getMessagingErrorCode() == MessagingErrorCode.INVALID_ARGUMENT) {
                return Result.TOKEN_GONE;
            }
            log.warn("Push not sent: {}", e.getMessage());
            return Result.FAILED;
        }
    }
}
