package com.tinride.rating;

import java.util.List;

/** Ratings as the apps read and send them (docs/api/rides.md, driver.md, admin.md in the app repo). */
public final class RatingDtos {

    private RatingDtos() {
    }

    /** [stars] 1–5; [tags] from the side's list; [note] up to 300 characters, optional. */
    public record RateBody(Integer stars, List<String> tags, String note) {
    }

    /** What the caller gave. */
    public record MyRating(int stars, List<String> tags) {
    }

    /** For HQ: one rating of a driver. */
    public record AdminRating(String rideId, String rideTitle, int stars, List<String> tags, String note, String at) {
    }
}
