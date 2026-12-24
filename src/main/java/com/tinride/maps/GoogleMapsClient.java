package com.tinride.maps;

import com.tinride.common.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

/**
 * Google Maps Platform over HTTP: Places API (New) for search and details, Routes API for routes, Geocoding API for
 * reverse geocoding. Field masks ask only for the fields used, which keeps each call in the cheapest billing tier.
 */
@Component
public class GoogleMapsClient implements MapsClient {

    private static final Logger log = LoggerFactory.getLogger(GoogleMapsClient.class);
    static final String UNAVAILABLE = "Place search isn't available right now. Please try again in a few minutes.";

    private final MapsProperties properties;
    private final RestClient http;

    public GoogleMapsClient(MapsProperties properties) {
        this.properties = properties;
        this.http = RestClient.builder().build();
        if (!properties.enabled()) {
            log.warn("GOOGLE_MAPS_API_KEY is not set: place search, fares and routes won't work until it is.");
        }
    }

    @Override
    public List<FoundPlace> search(String query, String sessionToken) {
        Map<String, Object> body = Map.of(
                "input", query,
                "sessionToken", sessionToken,
                "includedRegionCodes", List.of("ng"),
                "locationBias", Map.of("circle", Map.of(
                        "center", Map.of("latitude", properties.biasLat(), "longitude", properties.biasLng()),
                        "radius", properties.biasRadiusM())));
        JsonNode reply = call(() -> http.post().uri("https://places.googleapis.com/v1/places:autocomplete")
                .header("X-Goog-Api-Key", key())
                .header("X-Goog-FieldMask", "suggestions.placePrediction.placeId,suggestions.placePrediction.structuredFormat")
                .body(body).retrieve().body(JsonNode.class));
        List<FoundPlace> places = new ArrayList<>();
        for (JsonNode s : reply.path("suggestions")) {
            JsonNode p = s.path("placePrediction");
            if (p.isMissingNode()) continue;
            String name = p.path("structuredFormat").path("mainText").path("text").asString("");
            String address = p.path("structuredFormat").path("secondaryText").path("text").asString(null);
            places.add(new FoundPlace(p.path("placeId").asString(), name, address, null));
        }
        return places;
    }

    @Override
    public FoundPlace details(String placeId, String sessionToken) {
        JsonNode p = call(() -> http.get()
                .uri(b -> b.scheme("https").host("places.googleapis.com").path("/v1/places/{id}")
                        .queryParamIfPresent("sessionToken", java.util.Optional.ofNullable(sessionToken)).build(placeId))
                .header("X-Goog-Api-Key", key())
                .header("X-Goog-FieldMask", "id,displayName,formattedAddress,location")
                .retrieve().body(JsonNode.class));
        JsonNode loc = p.path("location");
        return new FoundPlace(p.path("id").asString(placeId), p.path("displayName").path("text").asString(""),
                p.path("formattedAddress").asString(null), new GeoPoint(loc.path("latitude").asDouble(), loc.path("longitude").asDouble()));
    }

    @Override
    public FoundPlace reverse(GeoPoint point) {
        JsonNode reply = call(() -> http.get()
                .uri(b -> b.scheme("https").host("maps.googleapis.com").path("/maps/api/geocode/json")
                        .queryParam("latlng", point.lat() + "," + point.lng()).queryParam("key", key()).build())
                .retrieve().body(JsonNode.class));
        JsonNode first = reply.path("results").path(0);
        if (first.isMissingNode()) return new FoundPlace(null, "Your location", null, point);
        String address = first.path("formatted_address").asString("");
        // "12 Bauchi Rd, Jos 930101, Plateau, Nigeria": the first part names it
        String name = address.contains(",") ? address.substring(0, address.indexOf(',')) : address;
        return new FoundPlace(first.path("place_id").asString(null), name, address, point);
    }

    @Override
    public Route route(GeoPoint from, GeoPoint to) {
        Map<String, Object> body = Map.of(
                "origin", waypoint(from), "destination", waypoint(to),
                "travelMode", "DRIVE", "routingPreference", "TRAFFIC_AWARE");
        JsonNode reply = call(() -> http.post().uri("https://routes.googleapis.com/directions/v2:computeRoutes")
                .header("X-Goog-Api-Key", key())
                .header("X-Goog-FieldMask", "routes.distanceMeters,routes.duration,routes.polyline.encodedPolyline")
                .body(body).retrieve().body(JsonNode.class));
        JsonNode r = reply.path("routes").path(0);
        if (r.isMissingNode()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "We couldn't find a road route between these places. Check them and try again.");
        }
        // Duration comes as "1234s"
        int seconds = Integer.parseInt(r.path("duration").asString("0s").replace("s", ""));
        return new Route(r.path("distanceMeters").asInt(), seconds, r.path("polyline").path("encodedPolyline").asString(null));
    }

    private static Map<String, Object> waypoint(GeoPoint p) {
        return Map.of("location", Map.of("latLng", Map.of("latitude", p.lat(), "longitude", p.lng())));
    }

    private String key() {
        if (!properties.enabled()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE);
        return properties.apiKey();
    }

    private static JsonNode call(java.util.function.Supplier<JsonNode> request) {
        try {
            JsonNode reply = request.get();
            if (reply == null) throw new ApiException(HttpStatus.BAD_GATEWAY, UNAVAILABLE);
            return reply;
        } catch (RestClientException e) {
            log.warn("Google Maps call failed: {}", e.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, UNAVAILABLE);
        }
    }
}
