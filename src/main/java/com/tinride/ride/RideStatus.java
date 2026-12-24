package com.tinride.ride;

import java.util.EnumSet;
import java.util.Set;

public enum RideStatus {
    SEARCHING, ACCEPTED, ARRIVED, IN_PROGRESS, COMPLETED, CANCELLED;

    /** Not finished: the passenger can't book another, the driver can't take another. */
    public static final Set<RideStatus> ACTIVE = EnumSet.of(SEARCHING, ACCEPTED, ARRIVED, IN_PROGRESS);
    /** A driver is on it. */
    public static final Set<RideStatus> WITH_DRIVER = EnumSet.of(ACCEPTED, ARRIVED, IN_PROGRESS);
}
