package com.globalunderscore.gupay.merchant;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.globalunderscore.gupay.payment.PaymentEnums.Flow;
import com.globalunderscore.gupay.provider.ProviderRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Where a merchant may route a flow: enabled capabilities on active provider accounts of this deployment's
 * environment, with an adapter present. A tenant id alone never opens a flow: the capability row must exist.
 */
@Service
public class CapabilityService {

    public record Route(MerchantCapabilityEntity capability, ProviderAccountEntity account) {
    }

    private final MerchantCapabilityRepository capabilities;
    private final ProviderAccountRepository accounts;
    private final ProviderRegistry registry;

    public CapabilityService(MerchantCapabilityRepository capabilities, ProviderAccountRepository accounts, ProviderRegistry registry) {
        this.capabilities = capabilities;
        this.accounts = accounts;
        this.registry = registry;
    }

    @Transactional(readOnly = true)
    public List<Route> collectionRoutes(UUID merchantId, Flow flow, String country, String currency, long amountMinor) {
        List<Route> routes = new ArrayList<>();
        if (!flow.isImplemented()) {
            return routes;
        }
        for (MerchantCapabilityEntity cap : capabilities.findByMerchantIdAndFlowAndCountryAndCurrencyAndEnabledTrue(merchantId,
                flow, country, currency)) {
            if (!cap.accepts(amountMinor)) {
                continue;
            }
            accounts.findById(cap.getProviderAccountId()).filter(registry::usable).ifPresent(a -> routes.add(new Route(cap, a)));
        }
        return routes;
    }

    @Transactional(readOnly = true)
    public Optional<Route> collectionRoute(UUID merchantId, Flow flow, String country, String currency, long amountMinor,
                                           String providerMethod) {
        return collectionRoutes(merchantId, flow, country, currency, amountMinor).stream()
                .filter(r -> r.capability().getProviderMethod().equals(providerMethod)).findFirst();
    }

    /** Refunds go back through the provider account that collected; that account needs an enabled REFUND capability. */
    @Transactional(readOnly = true)
    public Optional<Route> refundRoute(UUID merchantId, UUID providerAccountId) {
        Optional<ProviderAccountEntity> account = accounts.findById(providerAccountId).filter(registry::usable);
        return account.flatMap(providerAccountEntity -> capabilities.findByMerchantIdAndProviderAccountIdAndFlowAndEnabledTrue(merchantId, providerAccountId, Flow.REFUND)
                .stream().findFirst().map(cap -> new Route(cap, providerAccountEntity)));
    }
}
