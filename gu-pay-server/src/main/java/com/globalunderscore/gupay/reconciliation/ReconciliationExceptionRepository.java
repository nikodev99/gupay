package com.globalunderscore.gupay.reconciliation;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReconciliationExceptionRepository extends JpaRepository<ReconciliationExceptionEntity, UUID> {

    boolean existsByDedupKeyAndStatus(String dedupKey, ReconciliationExceptionEntity.Status status);

    Page<ReconciliationExceptionEntity> findByStatusOrderByDetectedAtDesc(ReconciliationExceptionEntity.Status status, Pageable page);

    Page<ReconciliationExceptionEntity> findAllByOrderByDetectedAtDesc(Pageable page);

    List<ReconciliationExceptionEntity> findByIntentIdOrderByDetectedAt(UUID intentId);

    @Query("select e.severity, count(e) from ReconciliationExceptionEntity e where e.status = "
            + "com.globalunderscore.gupay.reconciliation.ReconciliationExceptionEntity.Status.OPEN group by e.severity")
    List<Object[]> countOpenBySeverity();
}
