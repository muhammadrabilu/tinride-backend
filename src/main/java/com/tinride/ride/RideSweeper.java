package com.tinride.ride;

import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cancels rides nobody accepted in time, so a passenger who closed the app isn't left with a ride searching forever.
 * Reading a ride does the same, so the passenger sees it straight away.
 */
@Component
public class RideSweeper {

    private final RideService rides;

    public RideSweeper(RideService rides) {
        this.rides = rides;
    }

    @Scheduled(fixedDelayString = "${tinride.rides.sweep-ms:15000}", initialDelay = 15000)
    public void expireUnanswered() {
        try {
            rides.expireUnanswered();
        } catch (ObjectOptimisticLockingFailureException e) {
            // Changed at the same moment (accepted, cancelled): the next sweep looks again
        }
    }
}
