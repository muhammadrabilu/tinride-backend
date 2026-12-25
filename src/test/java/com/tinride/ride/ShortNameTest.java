package com.tinride.ride;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The passenger's name on a driver's Trips: enough to recognise the trip, no more. */
class ShortNameTest {

    @Test
    void firstNameAndInitial() {
        assertThat(TripHistoryService.shortName("Ahmed Danladi")).isEqualTo("Ahmed D.");
        assertThat(TripHistoryService.shortName("  amina  musa yusuf ")).isEqualTo("amina Y.");
        assertThat(TripHistoryService.shortName("Grace")).isEqualTo("Grace");
        assertThat(TripHistoryService.shortName(" ")).isNull();
        assertThat(TripHistoryService.shortName(null)).isNull();
    }
}
