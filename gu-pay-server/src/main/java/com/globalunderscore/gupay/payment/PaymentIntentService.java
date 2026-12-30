package com.globalunderscore.gupay.payment;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.merchant.CapabilityService;
import com.globalunderscore.gupay.merchant.MerchantEntity;
import com.globalunderscore.gupay.merchant.MerchantRepository;
import com.globalunderscore.gupay.payment.PaymentEnums.Purpose;
import com.globalunderscore.gupay.payment.api.PaymentApi;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.platform.crypto.Digests;
import com.globalunderscore.gupay.platform.crypto.KeyedHasher;
import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.security.ApiClient;
import com.globalunderscore.gupay.tenant.TenantEntity;
import com.globalunderscore.gupay.tenant.TenantRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Creation and reading of payment intents by applications. Idempotent on the Idempotency-Key header: the same key
 * with the same body returns the same intent (and checkout link); with another body it is refused.
 */
@Service
public class PaymentIntentService {

    private static final EnumSet<PaymentStatus> CLOSED = EnumSet.of(PaymentStatus.FAILED, PaymentStatus.EXPIRED, PaymentStatus.CANCELLED);

    private final PaymentIntentRepository intents;
    private final PaymentAttemptRepository attempts;
    private final TenantRepository tenants;
    private final MerchantRepository merchants;
    private final CapabilityService capabilities;
    private final PaymentHistory history;
    private final PaymentEvents events;
    private final KeyedHasher hasher;
    private final SecretCipher cipher;
    private final JsonMapper json;
    private final TransactionTemplate tx;
    private final GuPayProperties props;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public PaymentIntentService(PaymentIntentRepository intents, PaymentAttemptRepository attempts, TenantRepository tenants,
                                MerchantRepository merchants, CapabilityService capabilities, PaymentHistory history,
                                PaymentEvents events, KeyedHasher hasher, SecretCipher cipher, JsonMapper json,
                                TransactionTemplate tx, GuPayProperties props, Clock clock) {
        this.intents = intents;
        this.attempts = attempts;
        this.tenants = tenants;
        this.merchants = merchants;
        this.capabilities = capabilities;
        this.history = history;
        this.events = events;
        this.hasher = hasher;
        this.cipher = cipher;
        this.json = json;
        this.tx = tx;
        this.props = props;
        this.clock = clock;
    }

    public record Created(PaymentApi.PaymentIntentView view, boolean replay) {
    }

    public Created create(ApiClient client, PaymentApi.CreatePaymentIntent req, String idempotencyKey) {
        IntentRules.validateIdempotencyKey(idempotencyKey);
        String requestHash = Digests.sha256Hex(canonical(req));
        Optional<Created> replay = replay(client, idempotencyKey, requestHash);
        if (replay.isPresent()) {
            return replay.get();
        }
        try {
            return tx.execute(_ -> doCreate(client, req, idempotencyKey, requestHash));
        } catch (DataIntegrityViolationException e) {
            // a concurrent request with the same key, or a live intent for the same reference
            Optional<Created> raced = replay(client, idempotencyKey, requestHash);
            if (raced.isPresent()) {
                return raced.get();
            }
            throw alreadyOpen(client, req);
        }
    }

    private Created doCreate(ApiClient client, PaymentApi.CreatePaymentIntent req, String key, String requestHash) {
        ApiException.Validation v = new ApiException.Validation();
        PaymentEnums.Purpose purpose = parsePurpose(v, req.purpose());
        PaymentApi.Customer customer = req.customer() == null ? new PaymentApi.Customer(null, null, null) : req.customer();
        long amount = req.amountMinor() == null ? 0 : req.amountMinor();
        IntentRules.validateCreation(v, req.externalReference(), amount, req.currency(), req.country(), req.description(),
                customer.reference(), customer.name(), req.metadata());
        TenantEntity tenant = tenants.findById(client.tenantId()).orElseThrow();
        IntentRules.validateReturnUrl(v, "returnUrl", req.returnUrl(), tenant.getReturnOrigins());
        IntentRules.validateReturnUrl(v, "cancelUrl", req.cancelUrl(), tenant.getReturnOrigins());
        v.require(req.merchant() != null, "merchant", "required", "Merchant code required");
        v.throwIfAny();
        Duration ttl = IntentRules.ttl(req.expiresInMinutes(), props.checkout().defaultTtl());

        MerchantEntity merchant = merchants.findByCode(req.merchant())
                .orElseThrow(() -> ApiException.unprocessable("unknown_merchant", "Unknown merchant " + req.merchant()));
        if (!purpose.flow().isImplemented()) {
            throw ApiException.unprocessable("flow_not_enabled",
                    "Collections on behalf of clients are not enabled in this version of GU Pay");
        }
        if (merchant.getRelationship() != PaymentEnums.MerchantRelationship.GU_OWNED) {
            throw ApiException.unprocessable("flow_not_enabled", "This merchant cannot be used for a " + purpose + " payment");
        }
        if (!tenant.allows(merchant.getId(), purpose)) {
            throw ApiException.forbidden("merchant_not_allowed", "This application may not collect for this merchant and purpose");
        }
        if (!merchant.isActive()) {
            throw ApiException.unprocessable("merchant_not_active", "This merchant cannot receive payments at the moment");
        }
        if (capabilities.collectionRoutes(merchant.getId(), purpose.flow(), req.country(), req.currency(), amount).isEmpty()) {
            throw ApiException.unprocessable("no_payment_method",
                    "No payment method is enabled for this merchant, country, currency and amount");
        }

        Instant now = clock.instant();
        String token = Digests.randomToken(32);
        String phoneCipher = customer.phoneNumber() == null || customer.phoneNumber().isBlank() ? null
                : cipher.encrypt(customer.phoneNumber().strip());
        PaymentIntentEntity intent = new PaymentIntentEntity(Ids.next(now), tenant.getId(), merchant.getId(), purpose,
                req.externalReference(), amount, req.currency(), req.country(), req.description().strip(), customer.reference(),
                customer.name(), phoneCipher, json.writeValueAsString(req.metadata() == null ? Map.of() : new TreeMap<>(req.metadata())),
                req.returnUrl(), req.cancelUrl(), hasher.hash("checkout", token), cipher.encrypt(token),
                props.checkout().maxAttempts(), key, requestHash, now, now.plus(ttl));
        intents.saveAndFlush(intent);
        history.intent(intent.getId(), null, PaymentStatus.CREATED, "created by " + client.ref(), client.ref());
        return new Created(view(intent, null), false);
    }

    private Optional<Created> replay(ApiClient client, String key, String requestHash) {
        return tx.execute(_ -> intents.findByTenantIdAndIdempotencyKey(client.tenantId(), key).map(existing -> {
            if (!existing.getRequestHash().equals(requestHash)) {
                throw ApiException.unprocessable("idempotency_key_reused",
                        "This Idempotency-Key was already used with a different request");
            }
            return new Created(view(existing, latestAttempt(existing.getId())), true);
        }));
    }

    private ApiException alreadyOpen(ApiClient client, PaymentApi.CreatePaymentIntent req) {
        UUID existing = tx.execute(_ -> merchants.findByCode(req.merchant())
                .flatMap(m -> intents.findLive(client.tenantId(), m.getId(), req.externalReference(), CLOSED))
                .map(PaymentIntentEntity::getId).orElse(null));
        return new ApiException(409, "payment_already_open",
                "A payment for this reference is already open or paid; reuse it instead of creating another one", List.of(),
                existing == null ? Map.of() : Map.of("existingPaymentId", existing));
    }

    public PaymentApi.PaymentIntentView get(ApiClient client, UUID id) {
        return tx.execute(_ -> {
            PaymentIntentEntity intent = intents.findByIdAndTenantId(id, client.tenantId())
                    .orElseThrow(() -> ApiException.notFound("Payment"));
            return view(intent, latestAttempt(id));
        });
    }

    public List<PaymentApi.PaymentIntentView> findByReference(ApiClient client, String externalReference) {
        return tx.execute(_ -> intents.findByTenantIdAndExternalReferenceOrderByCreatedAtDesc(client.tenantId(), externalReference)
                .stream().map(i -> view(i, latestAttempt(i.getId()))).toList());
    }

    PaymentApi.PaymentIntentView view(PaymentIntentEntity intent, PaymentAttemptEntity attempt) {
        var data = events.paymentData(intent, attempt);
        boolean payable = intent.getStatus() == PaymentStatus.CREATED || intent.getStatus() == PaymentStatus.REQUIRES_CUSTOMER_ACTION
                || intent.getStatus() == PaymentStatus.PENDING;
        String checkoutUrl = payable ? props.publicBaseUrl() + "/checkout/" + cipher.decrypt(intent.getCheckoutTokenCipher()) : null;
        return new PaymentApi.PaymentIntentView(intent.getId(), intent.getStatus().name(), data.merchant(), data.purpose(),
                intent.getExternalReference(), intent.getAmountMinor(), intent.getCurrency(), intent.getCountry(),
                intent.getDescription(), intent.getCustomerReference(), checkoutUrl, intent.getExpiresAt(), intent.getCreatedAt(),
                intent.getSucceededAt(), intent.getRefundedMinor(), data.provider(), data.providerMethod(),
                data.providerTransactionId(), data.failureCode(), data.metadata());
    }

    private PaymentAttemptEntity latestAttempt(UUID intentId) {
        var list = attempts.findByIntentIdOrderByAttemptNo(intentId);
        return list.isEmpty() ? null : list.getLast();
    }

    private static Purpose parsePurpose(ApiException.Validation v, String value) {
        try {
            return Purpose.valueOf(Objects.requireNonNull(value));
        } catch (RuntimeException e) {
            v.require(false, "purpose", "invalid", "GU_SUBSCRIPTION, GU_SOFTWARE_PURCHASE or CLIENT_CHECKOUT");
            return Purpose.GU_SUBSCRIPTION;
        }
    }

    /** Field order is fixed; metadata sorted; the phone is part of the request (same key + other phone = other request). */
    static String canonical(PaymentApi.CreatePaymentIntent r) {
        PaymentApi.Customer c = r.customer() == null ? new PaymentApi.Customer(null, null, null) : r.customer();
        String metadata = r.metadata() == null ? "" : new TreeMap<>(r.metadata()).entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("&"));
        return String.join("\u001f", String.valueOf(r.merchant()), String.valueOf(r.purpose()), String.valueOf(r.externalReference()),
                String.valueOf(r.amountMinor()), String.valueOf(r.currency()), String.valueOf(r.country()),
                String.valueOf(r.description()), String.valueOf(c.reference()), String.valueOf(c.name()),
                String.valueOf(c.phoneNumber()), String.valueOf(r.expiresInMinutes()), String.valueOf(r.returnUrl()),
                String.valueOf(r.cancelUrl()), metadata);
    }
}
