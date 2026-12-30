package com.globalunderscore.gupay.tenant;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookEndpointRepository extends JpaRepository<WebhookEndpointEntity, UUID> {

    List<WebhookEndpointEntity> findByTenantIdAndStatus(UUID tenantId, WebhookEndpointEntity.Status status);

    List<WebhookEndpointEntity> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
