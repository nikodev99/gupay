package com.globalunderscore.gupay.ledger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerAccountRepository extends JpaRepository<LedgerAccountEntity, UUID> {

    Optional<LedgerAccountEntity> findByMerchantIdAndProviderAccountIdAndTypeAndCurrency(UUID merchantId, UUID providerAccountId,
                                                                                         Posting.AccountType type, String currency);

    List<LedgerAccountEntity> findByMerchantIdOrderByTypeAscCurrencyAsc(UUID merchantId);

    List<LedgerAccountEntity> findAllByOrderByMerchantIdAscTypeAscCurrencyAsc();
}
