package com.tinride.auth;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OtpCodeRepository extends JpaRepository<OtpCode, UUID> {

    Optional<OtpCode> findFirstByPhoneNumberOrderByCreatedAtDesc(String phoneNumber);

    Optional<OtpCode> findFirstByPhoneNumberAndUsedAtIsNullOrderByCreatedAtDesc(String phoneNumber);

    List<OtpCode> findByPhoneNumberAndCreatedAtAfterOrderByCreatedAtAsc(String phoneNumber, Instant after);

    List<OtpCode> findByPhoneNumberAndUsedAtIsNull(String phoneNumber);
}
