package com.tinride.user;

import java.util.Arrays;
import java.util.Optional;

/** Who the account is. Passengers, drivers and parks use the phone app; admins use the desktop admin app. */
public enum UserRole {
    PASSENGER, DRIVER, PARK, ADMIN;

    /** The lowercase name the apps send and read ("driver"). */
    public String apiName() {
        return name().toLowerCase();
    }

    public static Optional<UserRole> from(String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        return Arrays.stream(values()).filter(r -> r.name().equalsIgnoreCase(value.trim())).findFirst();
    }
}
