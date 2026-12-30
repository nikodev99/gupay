package com.globalunderscore.gupay.reconciliation;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StatementLineRepository extends JpaRepository<StatementLineEntity, Long> {

    List<StatementLineEntity> findByImportIdOrderByLineNo(UUID importId);

    boolean existsByOperationAndProviderRequestIdAndMatchStatusNot(String operation, UUID providerRequestId, String matchStatus);

    boolean existsByOperationAndProviderTransactionIdAndMatchStatusNot(String operation, String providerTransactionId, String matchStatus);
}
