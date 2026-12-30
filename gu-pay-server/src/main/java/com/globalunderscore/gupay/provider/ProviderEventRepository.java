package com.globalunderscore.gupay.provider;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProviderEventRepository extends JpaRepository<ProviderEventEntity, UUID> {

    List<ProviderEventEntity> findByProviderRequestIdOrderByReceivedAt(UUID providerRequestId);
}
