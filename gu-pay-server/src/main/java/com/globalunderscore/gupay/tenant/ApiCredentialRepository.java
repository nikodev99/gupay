package com.globalunderscore.gupay.tenant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApiCredentialRepository extends JpaRepository<ApiCredentialEntity, UUID> {

    Optional<ApiCredentialEntity> findByKeyId(String keyId);

    List<ApiCredentialEntity> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
