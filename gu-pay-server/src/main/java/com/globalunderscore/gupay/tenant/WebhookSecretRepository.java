package com.globalunderscore.gupay.tenant;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookSecretRepository extends JpaRepository<WebhookSecretEntity, UUID> {

    List<WebhookSecretEntity> findByEndpointIdOrderBySecretNoDesc(UUID endpointId);
}
