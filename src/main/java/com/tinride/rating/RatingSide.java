package com.tinride.rating;

import java.util.List;

/** Who gave the rating, and the tags each side may pick (shown below 5 stars). */
public enum RatingSide {
    /** The passenger rating the driver. */
    BY_PASSENGER(List.of("Driving", "Late", "Car condition", "Rude", "Wrong route", "Other")),
    /** The driver rating the passenger. */
    BY_DRIVER(List.of("Late at pickup", "Rude", "Didn't pay", "Messy", "Other"));

    private final List<String> tags;

    RatingSide(List<String> tags) {
        this.tags = tags;
    }

    public List<String> tags() {
        return tags;
    }
}
