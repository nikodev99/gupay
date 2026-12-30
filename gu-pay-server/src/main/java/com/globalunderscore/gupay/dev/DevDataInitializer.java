package com.globalunderscore.gupay.dev;

import com.globalunderscore.gupay.ledger.LedgerService;
import com.globalunderscore.gupay.merchant.MerchantCapabilityEntity;
import com.globalunderscore.gupay.merchant.MerchantCapabilityRepository;
import com.globalunderscore.gupay.merchant.MerchantEntity;
import com.globalunderscore.gupay.merchant.MerchantRepository;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.merchant.ProviderAccountRepository;
import com.globalunderscore.gupay.payment.PaymentEnums.Flow;
import com.globalunderscore.gupay.payment.PaymentEnums.MerchantRelationship;
import com.globalunderscore.gupay.payment.PaymentEnums.Method;
import com.globalunderscore.gupay.payment.PaymentEnums.Provider;
import com.globalunderscore.gupay.payment.PaymentEnums.Purpose;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.platform.crypto.KeyedHasher;
import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.security.ApiKeys;
import com.globalunderscore.gupay.tenant.ApiCredentialEntity;
import com.globalunderscore.gupay.tenant.ApiCredentialRepository;
import com.globalunderscore.gupay.tenant.TenantEntity;
import com.globalunderscore.gupay.tenant.TenantRepository;
import com.globalunderscore.gupay.tenant.WebhookEndpointEntity;
import com.globalunderscore.gupay.tenant.WebhookEndpointRepository;
import com.globalunderscore.gupay.tenant.WebhookSecretEntity;
import com.globalunderscore.gupay.tenant.WebhookSecretRepository;
import com.globalunderscore.gupay.webhook.WebhookSigner;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Development data, created once: merchant "gu" (Global Underscore, GU_OWNED) with a SIMULATOR account and MTN/Airtel
 * collection + refund capabilities in COG/XAF; applications "fms" and "gu-website". The FMS API key and webhook secret
 * are printed once in the log at creation (dev only — never do this elsewhere).
 */
@Component
@Profile("dev")
public class DevDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevDataInitializer.class);

    private final MerchantRepository merchants;
    private final ProviderAccountRepository accounts;
    private final MerchantCapabilityRepository capabilities;
    private final TenantRepository tenants;
    private final ApiCredentialRepository credentials;
    private final WebhookEndpointRepository endpoints;
    private final WebhookSecretRepository secrets;
    private final LedgerService ledger;
    private final KeyedHasher hasher;
    private final SecretCipher cipher;
    private final TransactionTemplate tx;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public DevDataInitializer(MerchantRepository merchants, ProviderAccountRepository accounts, MerchantCapabilityRepository capabilities,
                              TenantRepository tenants, ApiCredentialRepository credentials, WebhookEndpointRepository endpoints,
                              WebhookSecretRepository secrets, LedgerService ledger, KeyedHasher hasher, SecretCipher cipher,
                              TransactionTemplate tx, Clock clock) {
        this.merchants = merchants;
        this.accounts = accounts;
        this.capabilities = capabilities;
        this.tenants = tenants;
        this.credentials = credentials;
        this.endpoints = endpoints;
        this.secrets = secrets;
        this.ledger = ledger;
        this.hasher = hasher;
        this.cipher = cipher;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public void run(@NonNull ApplicationArguments args) {
        if (merchants.findByCode("gu").isPresent()) {
            return;
        }
        tx.executeWithoutResult(_ -> {
            Instant now = clock.instant();
            MerchantEntity gu = merchants.save(new MerchantEntity(Ids.next(now), "gu", MerchantRelationship.GU_OWNED,
                    "Global Underscore SAS", "Global Underscore", "Global Underscore", "COG", MerchantEntity.Status.ACTIVE,
                    MerchantEntity.KybStatus.NOT_REQUIRED, true, now));
            ProviderAccountEntity sim = accounts.save(new ProviderAccountEntity(Ids.next(now), gu.getId(), Provider.SIMULATOR,
                    ProviderAccountEntity.Environment.SANDBOX, "Simulateur (dev)", "simulator", null, 2, now));
            for (String method : new String[]{"MTN_MOMO_COG", "AIRTEL_COG"}) {
                capabilities.save(new MerchantCapabilityEntity(Ids.next(now), gu.getId(), sim.getId(), Flow.GU_COLLECTION,
                        Method.MOBILE_MONEY, method, "COG", "XAF", 100L, 2_000_000L, true, "dev data", now));
                capabilities.save(new MerchantCapabilityEntity(Ids.next(now), gu.getId(), sim.getId(), Flow.REFUND,
                        Method.MOBILE_MONEY, method, "COG", "XAF", null, null, true, "dev data", now));
            }
            capabilities.flush();
            ledger.openAccounts(gu.getId(), sim.getId(), "XAF");

            TenantEntity fms = new TenantEntity(Ids.next(now), "fms", "FMS", TenantEntity.Kind.GU_PRODUCT, now);
            fms.update("FMS", TenantEntity.Status.ACTIVE, Set.of("http://localhost:5173"),
                    Set.of(new TenantEntity.MerchantPurpose(gu.getId(), Purpose.GU_SUBSCRIPTION)), now);
            tenants.save(fms);
            TenantEntity site = new TenantEntity(Ids.next(now), "gu-website", "Site Global Underscore", TenantEntity.Kind.GU_WEBSITE, now);
            site.update("Site Global Underscore", TenantEntity.Status.ACTIVE, Set.of("http://localhost:3000"),
                    Set.of(new TenantEntity.MerchantPurpose(gu.getId(), Purpose.GU_SOFTWARE_PURCHASE)), now);
            tenants.save(site);

            ApiKeys.Generated key = ApiKeys.generate();
            credentials.save(new ApiCredentialEntity(Ids.next(now), fms.getId(), key.keyId(), hasher.hash("api-key", key.secret()),
                    Set.of("payments:write", "payments:read", "refunds:write", "refunds:read"), "FMS dev", null, "dev", now));
            WebhookEndpointEntity endpoint = endpoints.save(new WebhookEndpointEntity(Ids.next(now), fms.getId(),
                    "http://localhost:8080/api/gu-pay/events", "fms-server (dev)", "dev", now));
            String secret = WebhookSigner.newSecret();
            secrets.save(new WebhookSecretEntity(Ids.next(now), endpoint.getId(), 1, cipher.encrypt(secret), now));
            log.warn("""

                    ===== GU Pay development data created (shown once) =====
                    FMS API key:          {}
                    FMS webhook secret:   {}
                    Webhook URL:          http://localhost:8080/api/gu-pay/events
                    =========================================================""", key.fullKey(), secret);
        });
    }
}
