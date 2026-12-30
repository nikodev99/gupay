package com.globalunderscore.gupay.webhook;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookAttemptRepository extends JpaRepository<WebhookAttemptEntity, Long> {

    List<WebhookAttemptEntity> findByDeliveryIdOrderById(UUID deliveryId);
}
