package com.tinride.maps;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Google Maps Platform (tinride.maps.*). The key is the backend's own (Places API (New), Routes API, Geocoding API),
 * restricted to the server; the phone apps have separate keys for showing maps.
 *
 * @param apiKey    GOOGLE_MAPS_API_KEY; empty turns place search and routes off with a clear message
 * @param biasLat   searches prefer places around here (Jos)
 * @param biasLng   see biasLat
 * @param biasRadiusM how far around the bias point to prefer, in metres (Google's maximum is 50 km)
 */
@ConfigurationProperties("tinride.maps")
public record MapsProperties(String apiKey, double biasLat, double biasLng, double biasRadiusM) {

    public boolean enabled() {
        return apiKey != null && !apiKey.isBlank();
    }
}
