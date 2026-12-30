package com.globalunderscore.gupay.merchant;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeeRuleRepository extends JpaRepository<FeeRuleEntity, UUID> {

    List<FeeRuleEntity> findByProviderAccountIdAndOperationAndCurrency(UUID providerAccountId, String operation, String currency);

    List<FeeRuleEntity> findByProviderAccountId(UUID providerAccountId);
}
