package com.tinride.ride;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RideRepository extends JpaRepository<Ride, UUID> {

    Optional<Ride> findFirstByPassengerIdAndStatusInOrderByCreatedAtDesc(UUID passengerId, Collection<RideStatus> statuses);

    Optional<Ride> findFirstByDriverIdAndStatusInOrderByCreatedAtDesc(UUID driverId, Collection<RideStatus> statuses);

    boolean existsByDriverIdAndStatusIn(UUID driverId, Collection<RideStatus> statuses);

    List<Ride> findByStatusAndVehicleOrderBySearchStartedAtAsc(RideStatus status, Vehicle vehicle);

    List<Ride> findByStatusAndSearchStartedAtBefore(RideStatus status, Instant before);

    List<Ride> findByOfferedToAndOfferExpiresAtAfter(UUID driverId, Instant now);

    long countByStatus(RideStatus status);

    long countByCreatedAtAfter(Instant after);

    long countByDriverIdAndStatus(UUID driverId, RideStatus status);

    long countByPassengerIdAndStatus(UUID passengerId, RideStatus status);

    List<Ride> findByDriverIdAndStatusAndCompletedAtAfter(UUID driverId, RideStatus status, Instant after);

    @Query("select coalesce(sum(r.commission), 0) from Ride r where r.driver.id = ?1 and r.status = com.tinride.ride.RideStatus.COMPLETED")
    long commissionOwed(UUID driverId);

    List<Ride> findTop20ByDriverIdAndStatusOrderByCompletedAtDesc(UUID driverId, RideStatus status);

    List<Ride> findByDriverIdAndStatusIn(UUID driverId, java.util.Collection<RideStatus> statuses);

    List<Ride> findByPassengerIdAndStatusInOrderByCreatedAtDesc(UUID passengerId, java.util.Collection<RideStatus> statuses,
                                                                org.springframework.data.domain.Pageable page);

    /** The passenger's recent drop-offs, newest first. */
    List<Ride> findTop20ByPassengerIdOrderByCreatedAtDesc(UUID passengerId);
}
