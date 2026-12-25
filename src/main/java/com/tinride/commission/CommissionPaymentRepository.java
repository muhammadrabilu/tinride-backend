package com.tinride.commission;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CommissionPaymentRepository extends JpaRepository<CommissionPayment, UUID> {

    /** Everything Tin HQ received from this driver (reversals are negative). */
    @Query("select coalesce(sum(p.amount), 0) from CommissionPayment p where p.driver.id = ?1 and p.status = com.tinride.commission.PaymentStatus.APPROVED")
    long approvedTotal(UUID driverId);

    List<CommissionPayment> findByDriverIdOrderByCreatedAtDesc(UUID driverId);

    Optional<CommissionPayment> findFirstByDriverIdAndStatusOrderByCreatedAtDesc(UUID driverId, PaymentStatus status);

    boolean existsByDriverIdAndStatus(UUID driverId, PaymentStatus status);

    Page<CommissionPayment> findByStatus(PaymentStatus status, Pageable page);

    long countByStatus(PaymentStatus status);
}
