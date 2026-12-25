package com.tinride.commission;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FlagLogRepository extends JpaRepository<FlagLog, UUID> {

    List<FlagLog> findTop50ByDriverIdOrderByAtDesc(UUID driverId);
}
