package com.tinride.user;

import com.tinride.ride.Vehicle;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DriverProfileRepository extends JpaRepository<DriverProfile, UUID> {

    /** Drivers who could take a ride of this type now: approved, online, and still polling. */
    List<DriverProfile> findByApprovedTrueAndOnlineTrueAndVehicleTypeAndLastSeenAtAfter(Vehicle vehicleType, Instant seenAfter);

    long countByApprovedTrueAndOnlineTrueAndLastSeenAtAfter(Instant seenAfter);

    org.springframework.data.domain.Page<DriverProfile> findByCommissionFlaggedTrue(org.springframework.data.domain.Pageable page);

    long countByCommissionFlaggedTrue();

    List<DriverProfile> findByStatus(DriverStatus status);

    Optional<DriverProfile> findByIdNumber(String idNumber);

    Optional<DriverProfile> findByPlateNumber(String plateNumber);

    @Query("select d from DriverProfile d where (?1 = com.tinride.user.DriverStatus.PENDING and (d.status = ?1 or (d.status is null and d.approved = false)))"
            + " or (?1 = com.tinride.user.DriverStatus.APPROVED and (d.status = ?1 or (d.status is null and d.approved = true)))"
            + " or (?1 <> com.tinride.user.DriverStatus.PENDING and ?1 <> com.tinride.user.DriverStatus.APPROVED and d.status = ?1)")
    Page<DriverProfile> findByStatus(DriverStatus status, Pageable pageable);

    @Query("select coalesce(max(cast(substring(d.idNumber, 8) as integer)), 0) from DriverProfile d where d.idNumber like 'TR-JOS-%'")
    int highestIdNumber();
}
