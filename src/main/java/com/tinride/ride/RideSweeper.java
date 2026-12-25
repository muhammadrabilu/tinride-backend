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
    private final DispatchService dispatch;

    public RideSweeper(RideService rides, DispatchService dispatch) {
        this.rides = rides;
        this.dispatch = dispatch;
    }

    /** Offers that ran out (20 s) go to the next driver, with a push, without waiting for anyone to poll. */
    @Scheduled(fixedDelayString = "${tinride.rides.offer-ms:3000}", initialDelay = 5000)
    public void offerWaitingRides() {
        try {
            dispatch.offerWaitingRides();
        } catch (ObjectOptimisticLockingFailureException e) {
            // A driver accepted or the passenger cancelled at that moment: the next round looks again
        }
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
