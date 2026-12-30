package com.globalunderscore.gupay.provider;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.payment.PaymentEnums.Provider;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.globalunderscore.gupay.platform.error.ApiException;
import org.springframework.stereotype.Component;

/** The provider adapters present in this deployment. */
@Component
public class ProviderRegistry {

    private final Map<Provider, PaymentProvider> providers = new EnumMap<>(Provider.class);
    private final GuPayProperties props;

    public ProviderRegistry(List<PaymentProvider> adapters, GuPayProperties props) {
        adapters.forEach(a -> providers.put(a.code(), a));
        this.props = props;
    }

    public PaymentProvider get(Provider provider) {
        PaymentProvider adapter = providers.get(provider);
        if (adapter == null) {
            throw ApiException.unavailable("provider_unavailable", "This payment provider is not available");
        }
        return adapter;
    }

    public boolean has(Provider provider) {
        return providers.containsKey(provider);
    }

    /** Only accounts of this deployment's environment are used. */
    public boolean usable(ProviderAccountEntity account) {
        return account.isActive() && account.getEnvironment().name().equals(props.environment()) && has(account.getProvider());
    }
}
