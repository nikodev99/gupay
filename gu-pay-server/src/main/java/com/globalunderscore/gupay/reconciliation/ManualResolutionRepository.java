package com.globalunderscore.gupay.reconciliation;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ManualResolutionRepository extends JpaRepository<ManualResolutionEntity, UUID> {

    List<ManualResolutionEntity> findByStatusOrderByRequestedAt(ManualResolutionEntity.Status status);

    List<ManualResolutionEntity> findByAttemptIdOrderByRequestedAt(UUID attemptId);
}
