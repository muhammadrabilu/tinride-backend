package com.tinride.ride;

import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** A ride that needs a driver is offered at once, once its change is saved (not at a driver's next poll). */
@Component
public class RideEventHandlers {

    private final DispatchService dispatch;

    public RideEventHandlers(DispatchService dispatch) {
        this.dispatch = dispatch;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void needsDriver(RideEvents.NeedsDriver e) {
        try {
            dispatch.offerWaitingRides();
        } catch (ObjectOptimisticLockingFailureException ex) {
            // Changed at the same moment: the sweeper offers it within seconds
        }
    }
}
