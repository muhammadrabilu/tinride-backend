package com.tinride.ride;

import com.tinride.common.ApiException;
import org.springframework.http.HttpStatus;

/** Vehicle types. Their fare factors are Tin HQ's settings (FareRules). */
public enum Vehicle {
    CAR("Car"), KEKE("Keke"), MOTORCYCLE("Motorcycle");

    private final String label;

    Vehicle(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static Vehicle from(String value) {
        if (value != null) for (Vehicle v : values()) if (v.name().equalsIgnoreCase(value.trim())) return v;
        throw new ApiException(HttpStatus.BAD_REQUEST, "Choose a car, keke or motorcycle.");
    }
}
