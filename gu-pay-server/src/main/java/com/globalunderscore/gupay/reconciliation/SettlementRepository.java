package com.globalunderscore.gupay.reconciliation;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SettlementRepository extends JpaRepository<SettlementEntity, UUID> {

    Optional<SettlementEntity> findByProviderAccountIdAndProviderSettlementIdAndWalletCurrencyAndWalletProvider(
            UUID providerAccountId, String providerSettlementId, String walletCurrency, String walletProvider);

    List<SettlementEntity> findBySettlementDateBetweenOrderBySettlementDateDesc(LocalDate from, LocalDate to);
}
