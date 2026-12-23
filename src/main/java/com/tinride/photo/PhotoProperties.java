package com.tinride.photo;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param dir           where profile photos are kept (a Docker volume in compose)
 * @param publicBaseUrl how phones reach this server, for the photo links in User.profileImage (PUBLIC_BASE_URL)
 */
@ConfigurationProperties("tinride.photos")
public record PhotoProperties(String dir, String publicBaseUrl) {

    public PhotoProperties {
        if (dir == null || dir.isBlank()) dir = "data/photos";
        if (publicBaseUrl == null || publicBaseUrl.isBlank()) publicBaseUrl = "http://localhost:8080";
        publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }
}
