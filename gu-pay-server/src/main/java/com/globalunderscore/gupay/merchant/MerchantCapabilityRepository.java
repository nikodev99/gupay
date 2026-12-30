package com.globalunderscore.gupay.merchant;

import java.util.List;
import java.util.UUID;

import com.globalunderscore.gupay.payment.PaymentEnums.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MerchantCapabilityRepository extends JpaRepository<MerchantCapabilityEntity, UUID> {

    List<MerchantCapabilityEntity> findByMerchantIdAndFlowAndCountryAndCurrencyAndEnabledTrue(UUID merchantId, Flow flow,
                                                                                              String country, String currency);

    List<MerchantCapabilityEntity> findByMerchantIdAndProviderAccountIdAndFlowAndEnabledTrue(UUID merchantId, UUID providerAccountId,
                                                                                             Flow flow);

    List<MerchantCapabilityEntity> findByMerchantId(UUID merchantId);
}
