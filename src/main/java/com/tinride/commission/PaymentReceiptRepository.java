package com.tinride.commission;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentReceiptRepository extends JpaRepository<PaymentReceipt, Long> {

    List<PaymentReceipt> findByDriverIdOrderByNumberDesc(UUID driverId);

    boolean existsByReverses(Long number);
}
