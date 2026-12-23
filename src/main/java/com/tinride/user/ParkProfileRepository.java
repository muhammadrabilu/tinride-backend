package com.tinride.user;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ParkProfileRepository extends JpaRepository<ParkProfile, UUID> {
}
