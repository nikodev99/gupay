package com.globalunderscore.gupay.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.globalunderscore.gupay.admin.AdminViews.*;
import com.globalunderscore.gupay.audit.AdminAudit;
import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.ledger.LedgerService;
import com.globalunderscore.gupay.merchant.*;
import com.globalunderscore.gupay.payment.PaymentEnums.*;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.platform.crypto.KeyedHasher;
import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.platform.money.CurrencyRules;
import com.globalunderscore.gupay.platform.net.OutboundUrlPolicy;
import com.globalunderscore.gupay.provider.ProviderCredentials;
import com.globalunderscore.gupay.provider.ProviderRegistry;
import com.globalunderscore.gupay.security.AdminActor;
import com.globalunderscore.gupay.security.ApiKeys;
import com.globalunderscore.gupay.tenant.*;
import com.globalunderscore.gupay.webhook.WebhookSigner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Configuration written by SUPER_ADMIN: merchants, provider accounts, capabilities, fee rules, applications, API keys,
 * webhook endpoints and their secrets. Every write is audited. Secrets (API key, signing secret) are returned once.
 */
@Service
public class AdminConfigService {

    private final MerchantRepository merchants;
    private final ProviderAccountRepository accounts;
    private final MerchantCapabilityRepository capabilities;
    private final FeeRuleRepository feeRules;
    private final TenantRepository tenants;
    private final ApiCredentialRepository credentials;
    private final WebhookEndpointRepository endpoints;
    private final WebhookSecretRepository secrets;
    private final LedgerService ledger;
    private final ProviderRegistry registry;
    private final ProviderCredentials providerCredentials;
    private final OutboundUrlPolicy urlPolicy;
    private final KeyedHasher hasher;
    private final SecretCipher cipher;
    private final AdminAudit audit;
    private final TransactionTemplate tx;
    private final GuPayProperties props;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public AdminConfigService(MerchantRepository merchants, ProviderAccountRepository accounts, MerchantCapabilityRepository capabilities,
                              FeeRuleRepository feeRules, TenantRepository tenants, ApiCredentialRepository credentials,
                              WebhookEndpointRepository endpoints, WebhookSecretRepository secrets, LedgerService ledger,
                              ProviderRegistry registry, ProviderCredentials providerCredentials, OutboundUrlPolicy urlPolicy,
                              KeyedHasher hasher, SecretCipher cipher, AdminAudit audit, TransactionTemplate tx,
                              GuPayProperties props, Clock clock) {
        this.merchants = merchants;
        this.accounts = accounts;
        this.capabilities = capabilities;
        this.feeRules = feeRules;
        this.tenants = tenants;
        this.credentials = credentials;
        this.endpoints = endpoints;
        this.secrets = secrets;
        this.ledger = ledger;
        this.registry = registry;
        this.providerCredentials = providerCredentials;
        this.urlPolicy = urlPolicy;
        this.hasher = hasher;
        this.cipher = cipher;
        this.audit = audit;
        this.tx = tx;
        this.props = props;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------------------ merchants

    public List<AdminViews.MerchantRow> merchants() {
        return tx.execute(_ -> merchants.findAll().stream().map(AdminConfigService::row).toList());
    }

    public MerchantRow createMerchant(AdminActor actor, MerchantInput in) {
        ApiException.Validation v = new ApiException.Validation();
        v.require(in.code() != null && in.code().matches("[a-z0-9][a-z0-9_-]{1,39}"), "code", "invalid", "2-40 lower-case characters");
        MerchantRelationship relationship = parse(v, "relationship", in.relationship(), MerchantRelationship::valueOf);
        validateMerchant(v, in);
        v.throwIfAny();
        return tx.execute(s -> {
            if (merchants.findByCode(in.code()).isPresent()) {
                throw ApiException.conflict("code_taken", "A merchant already has this code");
            }
            MerchantEntity m = new MerchantEntity(Ids.next(), in.code(), relationship, in.legalName(), in.displayName(),
                    in.statementDescriptor(), in.country(), MerchantEntity.Status.ONBOARDING,
                    relationship == MerchantRelationship.GU_OWNED ? MerchantEntity.KybStatus.NOT_REQUIRED : MerchantEntity.KybStatus.PENDING,
                    in.refundApprovalRequired() == null || in.refundApprovalRequired(), clock.instant());
            merchants.saveAndFlush(m);
            audit.record(actor, "MERCHANT_CREATE", "MERCHANT", m.getId(), null, Map.of("code", in.code(), "relationship", relationship.name()));
            return row(m);
        });
    }

    public MerchantRow updateMerchant(AdminActor actor, UUID id, MerchantInput in) {
        ApiException.Validation v = new ApiException.Validation();
        validateMerchant(v, in);
        MerchantEntity.Status status = parse(v, "status", in.status(), MerchantEntity.Status::valueOf);
        MerchantEntity.KybStatus kyb = parse(v, "kybStatus", in.kybStatus(), MerchantEntity.KybStatus::valueOf);
        v.throwIfAny();
        return tx.execute(s -> {
            MerchantEntity m = merchants.findById(id).orElseThrow(() -> ApiException.notFound("Merchant"));
            m.update(in.legalName(), in.displayName(), in.statementDescriptor(), status, kyb, in.settlementProfileRef(),
                    in.refundApprovalRequired() == null || in.refundApprovalRequired(), clock.instant());
            merchants.saveAndFlush(m);       // the database refuses an ACTIVE sub-merchant without approved KYB
            audit.record(actor, "MERCHANT_UPDATE", "MERCHANT", id, null, Map.of("status", status.name(), "kybStatus", kyb.name()));
            return row(m);
        });
    }

    private static void validateMerchant(ApiException.Validation v, MerchantInput in) {
        v.require(in.legalName() != null && !in.legalName().isBlank() && in.legalName().length() <= 200, "legalName", "invalid", "Required");
        v.require(in.displayName() != null && !in.displayName().isBlank() && in.displayName().length() <= 80, "displayName", "invalid", "Required");
        v.require(in.statementDescriptor() != null && in.statementDescriptor().matches("[A-Za-z0-9 ]{4,22}"), "statementDescriptor",
                "invalid", "4-22 letters, digits or spaces (shown on the payer's phone)");
        v.require(in.country() != null && in.country().matches("[A-Z]{3}"), "country", "invalid", "ISO alpha-3, e.g. COG");
    }

    // ------------------------------------------------------------------------------------------ provider accounts

    public List<ProviderAccountRow> providerAccounts(UUID merchantId) {
        return tx.execute(s -> accounts.findByMerchantId(merchantId).stream().map(this::row).toList());
    }

    public ProviderAccountRow createProviderAccount(AdminActor actor, UUID merchantId, ProviderAccountInput in) {
        ApiException.Validation v = new ApiException.Validation();
        Provider provider = parse(v, "provider", in.provider(), Provider::valueOf);
        ProviderAccountEntity.Environment env = parse(v, "environment", in.environment(), ProviderAccountEntity.Environment::valueOf);
        validateAccount(v, in);
        v.require(provider != Provider.SIMULATOR || props.simulator().enabled(), "provider", "not_allowed",
                "The simulator only exists in development");
        v.throwIfAny();
        return tx.execute(s -> {
            merchants.findById(merchantId).orElseThrow(() -> ApiException.notFound("Merchant"));
            ProviderAccountEntity a = accounts.saveAndFlush(new ProviderAccountEntity(Ids.next(), merchantId, provider, env, in.label(),
                    in.credentialRef(), in.providerMerchantRef(), in.settlementDelayDays() == null ? 3 : in.settlementDelayDays(),
                    clock.instant()));
            audit.record(actor, "PROVIDER_ACCOUNT_CREATE", "PROVIDER_ACCOUNT", a.getId(), null,
                    Map.of("provider", provider.name(), "environment", env.name(), "credentialRef", in.credentialRef()));
            return row(a);
        });
    }

    public ProviderAccountRow updateProviderAccount(AdminActor actor, UUID id, ProviderAccountInput in) {
        ApiException.Validation v = new ApiException.Validation();
        validateAccount(v, in);
        ProviderAccountEntity.Status status = parse(v, "status", in.status(), ProviderAccountEntity.Status::valueOf);
        v.throwIfAny();
        return tx.execute(s -> {
            ProviderAccountEntity a = accounts.findById(id).orElseThrow(() -> ApiException.notFound("Provider account"));
            a.update(in.label(), in.credentialRef(), in.providerMerchantRef(), status,
                    in.settlementDelayDays() == null ? a.getSettlementDelayDays() : in.settlementDelayDays(), clock.instant());
            audit.record(actor, "PROVIDER_ACCOUNT_UPDATE", "PROVIDER_ACCOUNT", id, null, Map.of("status", status.name()));
            return row(a);
        });
    }

    private static void validateAccount(ApiException.Validation v, ProviderAccountInput in) {
        v.require(in.label() != null && !in.label().isBlank() && in.label().length() <= 80, "label", "invalid", "Required");
        v.require(in.credentialRef() != null && in.credentialRef().matches("[a-z0-9][a-z0-9-]{0,79}"), "credentialRef", "invalid",
                "Name of the server-side secret (gupay.secrets.<name>), never the secret itself");
        v.require(in.settlementDelayDays() == null || (in.settlementDelayDays() >= 0 && in.settlementDelayDays() <= 60),
                "settlementDelayDays", "invalid", "0-60");
    }

    // ------------------------------------------------------------------------------------------ capabilities

    public List<CapabilityRow> capabilities(UUID merchantId) {
        return tx.execute(s -> capabilities.findByMerchantId(merchantId).stream().map(AdminConfigService::row).toList());
    }

    public CapabilityRow createCapability(AdminActor actor, UUID merchantId, CapabilityInput in) {
        ApiException.Validation v = new ApiException.Validation();
        Flow flow = parse(v, "flow", in.flow(), Flow::valueOf);
        Method method = parse(v, "method", in.method(), Method::valueOf);
        v.require(in.providerMethod() != null && in.providerMethod().matches("[A-Z0-9_]{2,40}"), "providerMethod", "invalid",
                "Provider code, e.g. MTN_MOMO_COG");
        v.require(in.country() != null && in.country().matches("[A-Z]{3}"), "country", "invalid", "ISO alpha-3");
        v.require(CurrencyRules.isValid(in.currency()), "currency", "invalid", "ISO 4217");
        v.require(in.approvalReference() != null && !in.approvalReference().isBlank(), "approvalReference", "required",
                "Reference of the provider's written approval for this capability");
        v.throwIfAny();
        boolean enabled = Boolean.TRUE.equals(in.enabled());
        if (enabled && !flow.isImplemented()) {
            throw ApiException.unprocessable("flow_not_enabled", flow + " is not implemented in this version; it cannot be enabled");
        }
        return tx.execute(s -> {
            MerchantEntity m = merchants.findById(merchantId).orElseThrow(() -> ApiException.notFound("Merchant"));
            ProviderAccountEntity a = accounts.findById(in.providerAccountId()).filter(x -> x.getMerchantId().equals(merchantId))
                    .orElseThrow(() -> ApiException.unprocessable("invalid_account", "The provider account must belong to this merchant"));
            if (flow == Flow.GU_COLLECTION && m.getRelationship() != MerchantRelationship.GU_OWNED) {
                throw ApiException.unprocessable("flow_mismatch", "GU collections are for the GU-owned merchant only");
            }
            MerchantCapabilityEntity c = capabilities.saveAndFlush(new MerchantCapabilityEntity(Ids.next(), merchantId, a.getId(), flow,
                    method, in.providerMethod(), in.country(), in.currency(), in.minAmountMinor(), in.maxAmountMinor(), enabled,
                    in.approvalReference(), clock.instant()));
            ledger.openAccounts(merchantId, a.getId(), in.currency());
            audit.record(actor, "CAPABILITY_CREATE", "CAPABILITY", c.getId(), null,
                    Map.of("flow", flow.name(), "providerMethod", in.providerMethod(), "enabled", enabled));
            return row(c);
        });
    }

    public CapabilityRow updateCapability(AdminActor actor, UUID id, CapabilityInput in) {
        return tx.execute(s -> {
            MerchantCapabilityEntity c = capabilities.findById(id).orElseThrow(() -> ApiException.notFound("Capability"));
            boolean enabled = Boolean.TRUE.equals(in.enabled());
            if (enabled && !c.getFlow().isImplemented()) {
                throw ApiException.unprocessable("flow_not_enabled", c.getFlow() + " is not implemented in this version");
            }
            if (in.approvalReference() == null || in.approvalReference().isBlank()) {
                throw ApiException.unprocessable("approval_required", "Reference of the provider's approval required");
            }
            c.update(in.minAmountMinor(), in.maxAmountMinor(), enabled, in.approvalReference(), clock.instant());
            audit.record(actor, "CAPABILITY_UPDATE", "CAPABILITY", id, null, Map.of("enabled", enabled));
            return row(c);
        });
    }

    // ------------------------------------------------------------------------------------------ fee rules

    public List<FeeRuleRow> feeRules(UUID providerAccountId) {
        return tx.execute(s -> feeRules.findByProviderAccountId(providerAccountId).stream().map(AdminConfigService::row).toList());
    }

    public FeeRuleRow createFeeRule(AdminActor actor, UUID providerAccountId, FeeRuleInput in) {
        ApiException.Validation v = new ApiException.Validation();
        v.require(List.of("COLLECTION", "REFUND", "PAYOUT").contains(in.operation()), "operation", "invalid", "COLLECTION, REFUND or PAYOUT");
        v.require(CurrencyRules.isValid(in.currency()), "currency", "invalid", "ISO 4217");
        v.require(in.percentBps() != null && in.percentBps() >= 0 && in.percentBps() <= 10_000, "percentBps", "invalid", "0-10000 (100 = 1 %)");
        v.require(in.fixedMinor() == null || in.fixedMinor() >= 0, "fixedMinor", "invalid", "Positive or zero");
        v.require(in.validFrom() != null, "validFrom", "required", "Start date");
        v.require(in.sourceReference() != null && !in.sourceReference().isBlank(), "sourceReference", "required",
                "Where the fee comes from (agreement, price list)");
        v.throwIfAny();
        return tx.execute(s -> {
            accounts.findById(providerAccountId).orElseThrow(() -> ApiException.notFound("Provider account"));
            FeeRuleEntity f = feeRules.save(new FeeRuleEntity(Ids.next(), providerAccountId, in.operation(), in.providerMethod(),
                    in.currency(), in.percentBps(), in.fixedMinor() == null ? 0 : in.fixedMinor(), in.validFrom(), in.validTo(),
                    in.sourceReference(), clock.instant(), actor.ref()));
            audit.record(actor, "FEE_RULE_CREATE", "FEE_RULE", f.getId(), null, Map.of("percentBps", in.percentBps()));
            return row(f);
        });
    }

    // ------------------------------------------------------------------------------------------ tenants

    public List<TenantRow> tenants() {
        return tx.execute(s -> tenants.findAll().stream().map(AdminConfigService::row).toList());
    }

    public TenantRow createTenant(AdminActor actor, TenantInput in) {
        ApiException.Validation v = new ApiException.Validation();
        v.require(in.code() != null && in.code().matches("[a-z0-9][a-z0-9_-]{1,39}"), "code", "invalid", "2-40 lower-case characters");
        v.require(in.name() != null && !in.name().isBlank(), "name", "required", "Required");
        TenantEntity.Kind kind = parse(v, "kind", in.kind(), TenantEntity.Kind::valueOf);
        v.throwIfAny();
        return tx.execute(s -> {
            if (tenants.findByCode(in.code()).isPresent()) {
                throw ApiException.conflict("code_taken", "An application already has this code");
            }
            TenantEntity t = new TenantEntity(Ids.next(), in.code(), in.name(), kind, clock.instant());
            t.update(in.name(), TenantEntity.Status.ACTIVE, origins(in.returnOrigins()), purposes(in.merchantPurposes()), clock.instant());
            tenants.saveAndFlush(t);
            audit.record(actor, "TENANT_CREATE", "TENANT", t.getId(), null, Map.of("code", in.code()));
            return row(t);
        });
    }

    public TenantRow updateTenant(AdminActor actor, UUID id, TenantInput in) {
        ApiException.Validation v = new ApiException.Validation();
        TenantEntity.Status status = parse(v, "status", in.status(), TenantEntity.Status::valueOf);
        v.require(in.name() != null && !in.name().isBlank(), "name", "required", "Required");
        v.throwIfAny();
        return tx.execute(s -> {
            TenantEntity t = tenants.findById(id).orElseThrow(() -> ApiException.notFound("Application"));
            t.update(in.name(), status, origins(in.returnOrigins()), purposes(in.merchantPurposes()), clock.instant());
            audit.record(actor, "TENANT_UPDATE", "TENANT", id, null, Map.of("status", status.name()));
            return row(t);
        });
    }

    private Set<String> origins(List<String> input) {
        Set<String> out = new HashSet<>();
        for (String origin : input == null ? List.<String>of() : input) {
            String normalised = OutboundUrlPolicy.originOf(origin);
            if (normalised == null || !normalised.equals(origin.toLowerCase(java.util.Locale.ROOT).replaceAll("/$", ""))
                    || urlPolicy.rejectRegistration(normalised + "/") != null) {
                throw ApiException.unprocessable("invalid_origin", "Not an allowed origin: " + origin);
            }
            out.add(normalised);
        }
        return out;
    }

    private Set<TenantEntity.MerchantPurpose> purposes(List<MerchantPurposeInput> input) {
        Set<TenantEntity.MerchantPurpose> out = new HashSet<>();
        for (MerchantPurposeInput p : input == null ? List.<MerchantPurposeInput>of() : input) {
            merchants.findById(p.merchantId()).orElseThrow(() -> ApiException.unprocessable("unknown_merchant", "Unknown merchant"));
            Purpose purpose;
            try {
                purpose = Purpose.valueOf(p.purpose());
            } catch (RuntimeException e) {
                throw ApiException.unprocessable("invalid_purpose", "Unknown purpose " + p.purpose());
            }
            out.add(new TenantEntity.MerchantPurpose(p.merchantId(), purpose));
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------ API keys

    public List<CredentialRow> credentials(UUID tenantId) {
        return tx.execute(s -> credentials.findByTenantIdOrderByCreatedAtDesc(tenantId).stream().map(AdminConfigService::row).toList());
    }

    public CreatedCredential createCredential(AdminActor actor, UUID tenantId, CredentialInput in) {
        Set<String> scopes = in.scopes() == null ? Set.of() : Set.copyOf(in.scopes());
        if (scopes.isEmpty() || !ApiCredentialEntity.SCOPES.containsAll(scopes)) {
            throw ApiException.unprocessable("invalid_scopes", "Scopes among " + ApiCredentialEntity.SCOPES);
        }
        if (in.label() == null || in.label().isBlank() || in.label().length() > 80) {
            throw ApiException.unprocessable("label_required", "A label of at most 80 characters is required");
        }
        ApiKeys.Generated key = ApiKeys.generate();
        return tx.execute(s -> {
            tenants.findById(tenantId).orElseThrow(() -> ApiException.notFound("Application"));
            ApiCredentialEntity c = credentials.saveAndFlush(new ApiCredentialEntity(Ids.next(), tenantId, key.keyId(),
                    hasher.hash("api-key", key.secret()), scopes, in.label(), in.expiresAt(), actor.ref(), clock.instant()));
            audit.record(actor, "API_KEY_CREATE", "API_CREDENTIAL", c.getId(), null, Map.of("keyId", key.keyId(), "scopes", scopes));
            return new CreatedCredential(row(c), key.fullKey());
        });
    }

    public CredentialRow revokeCredential(AdminActor actor, UUID credentialId, String reason) {
        return tx.execute(s -> {
            ApiCredentialEntity c = credentials.findById(credentialId).orElseThrow(() -> ApiException.notFound("API key"));
            c.revoke(actor.ref(), clock.instant());
            audit.record(actor, "API_KEY_REVOKE", "API_CREDENTIAL", credentialId, reason, Map.of("keyId", c.getKeyId()));
            return row(c);
        });
    }

    // ------------------------------------------------------------------------------------------ webhook endpoints

    public List<EndpointRow> endpoints(UUID tenantId) {
        return tx.execute(s -> endpoints.findByTenantIdOrderByCreatedAtDesc(tenantId).stream().map(this::row).toList());
    }

    public CreatedSecret createEndpoint(AdminActor actor, UUID tenantId, EndpointInput in) {
        String rejected = in.url() == null ? "required" : urlPolicy.rejectRegistration(in.url());
        if (rejected != null || in.url().length() > 500) {
            throw ApiException.unprocessable("invalid_webhook_url", "Webhook URL refused: " + rejected);
        }
        String secret = WebhookSigner.newSecret();
        return tx.execute(s -> {
            tenants.findById(tenantId).orElseThrow(() -> ApiException.notFound("Application"));
            Instant now = clock.instant();
            WebhookEndpointEntity e = endpoints.save(new WebhookEndpointEntity(Ids.next(now), tenantId, in.url(),
                    in.description() == null ? "" : in.description(), actor.ref(), now));
            secrets.save(new WebhookSecretEntity(Ids.next(now), e.getId(), 1, cipher.encrypt(secret), now));
            audit.record(actor, "WEBHOOK_ENDPOINT_CREATE", "WEBHOOK_ENDPOINT", e.getId(), null, Map.of("url", in.url()));
            return new CreatedSecret(row(e), secret);
        });
    }

    /** New secret now; the previous one keeps signing during the overlap (both signatures are sent). */
    public CreatedSecret rotateSecret(AdminActor actor, UUID endpointId, String reason) {
        String secret = WebhookSigner.newSecret();
        return tx.execute(s -> {
            WebhookEndpointEntity e = endpoints.findById(endpointId).orElseThrow(() -> ApiException.notFound("Webhook endpoint"));
            Instant now = clock.instant();
            List<WebhookSecretEntity> existing = secrets.findByEndpointIdOrderBySecretNoDesc(endpointId);
            int next = existing.isEmpty() ? 1 : existing.get(0).getSecretNo() + 1;
            for (WebhookSecretEntity old : existing) {
                if (old.getStatus() == WebhookSecretEntity.Status.ACTIVE) {
                    old.startRetiring(now.plus(props.webhooks().secretOverlap()));
                } else if (old.getStatus() == WebhookSecretEntity.Status.RETIRING) {
                    old.retire();
                }
            }
            secrets.flush();
            secrets.save(new WebhookSecretEntity(Ids.next(now), endpointId, next, cipher.encrypt(secret), now));
            audit.record(actor, "WEBHOOK_SECRET_ROTATE", "WEBHOOK_ENDPOINT", endpointId, reason, Map.of("secretNo", next));
            return new CreatedSecret(row(e), secret);
        });
    }

    public EndpointRow setEndpointStatus(AdminActor actor, UUID endpointId, boolean active, String reason) {
        return tx.execute(s -> {
            WebhookEndpointEntity e = endpoints.findById(endpointId).orElseThrow(() -> ApiException.notFound("Webhook endpoint"));
            if (active && urlPolicy.rejectRegistration(e.getUrl()) != null) {
                throw ApiException.unprocessable("invalid_webhook_url", "This URL is no longer allowed");
            }
            e.setStatus(active ? WebhookEndpointEntity.Status.ACTIVE : WebhookEndpointEntity.Status.DISABLED, clock.instant());
            audit.record(actor, active ? "WEBHOOK_ENDPOINT_ENABLE" : "WEBHOOK_ENDPOINT_DISABLE", "WEBHOOK_ENDPOINT", endpointId, reason, Map.of());
            return row(e);
        });
    }

    // ------------------------------------------------------------------------------------------ mapping

    private static <E> E parse(ApiException.Validation v, String field, String value, Function<String, E> parser) {
        try {
            return parser.apply(value);
        } catch (RuntimeException e) {
            v.require(false, field, "invalid", "Unknown value " + value);
            return null;
        }
    }

    static MerchantRow row(MerchantEntity m) {
        return new MerchantRow(m.getId(), m.getCode(), m.getRelationship().name(), m.getLegalName(), m.getDisplayName(),
                m.getStatementDescriptor(), m.getCountry(), m.getStatus().name(), m.getKybStatus().name(), m.getKybReviewedAt(),
                m.getSettlementProfileRef(), m.isRefundApprovalRequired(), m.getVersion());
    }

    ProviderAccountRow row(ProviderAccountEntity a) {
        return new ProviderAccountRow(a.getId(), a.getMerchantId(), a.getProvider().name(), a.getEnvironment().name(), a.getLabel(),
                a.getCredentialRef(), providerCredentials.configured(a), a.getProviderMerchantRef(), a.getStatus().name(),
                a.getSettlementDelayDays(), registry.usable(a));
    }

    static CapabilityRow row(MerchantCapabilityEntity c) {
        return new CapabilityRow(c.getId(), c.getMerchantId(), c.getProviderAccountId(), c.getFlow().name(), c.getFlow().isImplemented(),
                c.getMethod().name(), c.getProviderMethod(), c.getCountry(), c.getCurrency(), c.getMinAmountMinor(), c.getMaxAmountMinor(),
                c.isEnabled(), c.getApprovalReference());
    }

    static FeeRuleRow row(FeeRuleEntity f) {
        return new FeeRuleRow(f.getId(), f.getOperation(), f.getProviderMethod(), f.getCurrency(), f.getPercentBps(), f.getFixedMinor(),
                f.getValidFrom(), f.getValidTo(), f.getSourceReference(), f.getCreatedBy());
    }

    static TenantRow row(TenantEntity t) {
        return new TenantRow(t.getId(), t.getCode(), t.getName(), t.getKind().name(), t.getStatus().name(),
                t.getReturnOrigins().stream().sorted().toList(),
                t.getMerchantPurposes().stream().map(p -> new MerchantPurposeInput(p.getMerchantId(), p.getPurpose().name())).toList());
    }

    static CredentialRow row(ApiCredentialEntity c) {
        return new CredentialRow(c.getId(), c.getKeyId(), c.getLabel(), c.scopeSet().stream().sorted().toList(), c.getStatus().name(),
                c.getCreatedAt(), c.getCreatedBy(), c.getExpiresAt(), c.getRevokedAt(), c.getLastUsedAt());
    }

    EndpointRow row(WebhookEndpointEntity e) {
        List<SecretRow> rows = secrets.findByEndpointIdOrderBySecretNoDesc(e.getId()).stream()
                .map(x -> new SecretRow(x.getSecretNo(), x.getStatus().name(), x.getCreatedAt(), x.getRetireAt())).toList();
        return new EndpointRow(e.getId(), e.getTenantId(), e.getUrl(), e.getDescription(), e.getStatus().name(), e.getCreatedAt(), rows);
    }
}
