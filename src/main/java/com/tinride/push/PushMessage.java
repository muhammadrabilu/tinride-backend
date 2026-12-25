package com.tinride.push;

import java.util.Map;

/**
 * A notification. [data] tells the app what it's about (type, rideId) so a tap opens the right screen.
 *
 * @param urgent ride requests: high priority and the ringing "Ride requests" channel; trip updates are normal
 * @param silent nothing shown: the app acts on it (logged in elsewhere, account stopped)
 */
public record PushMessage(String title, String body, Map<String, String> data, boolean urgent, boolean silent) {

    public PushMessage(String title, String body, Map<String, String> data, boolean urgent) {
        this(title, body, data, urgent, false);
    }

    /** Android notification channels the app creates (PushChannels.kt in the app). */
    public static final String REQUESTS_CHANNEL = "ride_requests";
    public static final String TRIP_CHANNEL = "trip_updates";
}
