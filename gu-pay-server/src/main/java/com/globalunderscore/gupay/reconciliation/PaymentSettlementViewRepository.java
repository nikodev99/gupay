package com.globalunderscore.gupay.reconciliation;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentSettlementViewRepository extends JpaRepository<PaymentSettlementView, UUID> {

    @Query("select v from PaymentSettlementView v where v.settlementId is null and v.expectedSettlementDate < :before")
    List<PaymentSettlementView> findUnsettledExpectedBefore(@Param("before") LocalDate before);
}
