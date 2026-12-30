package com.globalunderscore.gupay.merchant;

import com.globalunderscore.gupay.merchant.ProviderAccountEntity.*;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProviderAccountRepository extends JpaRepository<ProviderAccountEntity, UUID> {

    List<ProviderAccountEntity> findByMerchantId(UUID merchantId);

    List<ProviderAccountEntity> findByEnvironmentAndStatus(Environment environment, Status status);
}
