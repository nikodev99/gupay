package com.globalunderscore.gupay.reconciliation;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WalletBalanceSnapshotRepository extends JpaRepository<WalletBalanceSnapshotEntity, Long> {

    List<WalletBalanceSnapshotEntity> findTop20ByProviderAccountIdOrderByTakenAtDesc(UUID providerAccountId);
}
