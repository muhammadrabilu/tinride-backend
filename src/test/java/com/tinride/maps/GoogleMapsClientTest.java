package com.tinride.maps;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tinride.common.ApiException;
import org.junit.jupiter.api.Test;

/** Without GOOGLE_MAPS_API_KEY, passengers get a plain message instead of an error page, and Google isn't called. */
class GoogleMapsClientTest {

    @Test
    void withoutAKeyPlaceSearchSaysItIsUnavailable() {
        GoogleMapsClient client = new GoogleMapsClient(new MapsProperties("", 9.9, 8.9, 50000));
        assertThatThrownBy(() -> client.search("market", "s"))
                .isInstanceOf(ApiException.class)
                .hasMessage("Place search isn't available right now. Please try again in a few minutes.");
        assertThatThrownBy(() -> client.route(new GeoPoint(9.9, 8.9), new GeoPoint(9.8, 8.8)))
                .isInstanceOf(ApiException.class);
    }
}
