package com.globalunderscore.gupay.payment;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentStatusChangeRepository extends JpaRepository<PaymentStatusChangeEntity, Long> {

    List<PaymentStatusChangeEntity> findByIntentIdOrderById(UUID intentId);
}
