package com.tinride.push;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param firebaseCredentials the Firebase service-account key (FIREBASE_CREDENTIALS): a path to the JSON file, or the
 *                            JSON itself. Empty: no pushes are sent (the rest of the server works).
 * @param titlePrefix         put before every title, e.g. "[dev] " so test pushes stand out
 */
@ConfigurationProperties("tinride.push")
public record PushProperties(String firebaseCredentials, String titlePrefix) {

    public PushProperties {
        if (titlePrefix == null) titlePrefix = "";
    }

    public boolean enabled() {
        return firebaseCredentials != null && !firebaseCredentials.isBlank();
    }
}
