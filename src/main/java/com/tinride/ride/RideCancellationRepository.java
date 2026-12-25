package com.tinride.ride;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RideCancellationRepository extends JpaRepository<RideCancellation, UUID> {

    List<RideCancellation> findByDriverId(UUID driverId);

    Optional<RideCancellation> findFirstByRideIdAndDriverIdOrderByAtDesc(UUID rideId, UUID driverId);
}
