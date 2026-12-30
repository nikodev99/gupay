package com.globalunderscore.gupay.reconciliation;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRunEntity, UUID> {

    Page<ReconciliationRunEntity> findAllByOrderByStartedAtDesc(Pageable page);
}
