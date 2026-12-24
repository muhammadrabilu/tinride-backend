package com.tinride.user;

/** Where a driver is with Tin HQ. Checks (NIN, licence, vehicle) are done in person at the office. */
public enum DriverStatus {
    /** Signed up; waiting for the office visit and approval. */
    PENDING,
    APPROVED,
    REJECTED,
    /** Was approved; stopped by Tin HQ. Gets no requests and can't go online. */
    SUSPENDED
}
