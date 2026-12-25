package com.tinride.user;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByPhoneNumber(String phoneNumber);

    long countByRoleAndDeletedAtIsNull(UserRole role);

    long countByRoleAndRatingCountGreaterThanEqualAndRatingAverageLessThanAndDeletedAtIsNull(UserRole role, int count, double average);

    java.util.List<User> findByRole(UserRole role);
}
