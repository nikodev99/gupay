package com.globalunderscore.gupay.payment;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.merchant.CapabilityService;
import com.globalunderscore.gupay.merchant.CapabilityService.Route;
import com.globalunderscore.gupay.merchant.MerchantEntity;
import com.globalunderscore.gupay.merchant.MerchantRepository;
import com.globalunderscore.gupay.payment.api.CheckoutApi;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.platform.PhoneNumbers;
import com.globalunderscore.gupay.platform.RateLimiter;
import com.globalunderscore.gupay.platform.crypto.KeyedHasher;
import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.platform.money.CurrencyRules;
import com.globalunderscore.gupay.provider.PaymentProvider;
import com.globalunderscore.gupay.provider.ProviderRegistry;
import com.globalunderscore.gupay.webhook.Events;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The hosted checkout: what the payer sees and does, found by the unguessable token of the checkout link.
 * The page shows only server-side state; it never decides that a payment succeeded.
 */
@Service
public class CheckoutService {

    private static final Duration CHECK_AFTER = Duration.ofSeconds(12);

    private record Loaded(PaymentIntentEntity intent, MerchantEntity merchant, PaymentAttemptEntity live, PaymentAttemptEntity last) {
    }

    private final PaymentIntentRepository intents;
    private final PaymentAttemptRepository attempts;
    private final MerchantRepository merchants;
    private final CapabilityService capabilities;
    private final ProviderRegistry registry;
    private final PaymentOrchestrator orchestrator;
    private final PaymentHistory history;
    private final PaymentEvents events;
    private final KeyedHasher hasher;
    private final SecretCipher cipher;
    private final RateLimiter rateLimiter;
    private final TransactionTemplate tx;
    private final GuPayProperties props;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public CheckoutService(PaymentIntentRepository intents, PaymentAttemptRepository attempts, MerchantRepository merchants,
                           CapabilityService capabilities, ProviderRegistry registry, PaymentOrchestrator orchestrator,
                           PaymentHistory history, PaymentEvents events, KeyedHasher hasher, SecretCipher cipher,
                           RateLimiter rateLimiter, TransactionTemplate tx, GuPayProperties props, Clock clock) {
        this.intents = intents;
        this.attempts = attempts;
        this.merchants = merchants;
        this.capabilities = capabilities;
        this.registry = registry;
        this.orchestrator = orchestrator;
        this.history = history;
        this.events = events;
        this.hasher = hasher;
        this.cipher = cipher;
        this.rateLimiter = rateLimiter;
        this.tx = tx;
        this.props = props;
        this.clock = clock;
    }

    public CheckoutApi.Session session(String token, String clientIp) {
        rateLimiter.check("checkout-read:" + clientIp, 240, 60);
        Loaded l = load(token);
        PaymentAttemptEntity live = l.live();
        Instant now = clock.instant();
        if (live != null && live.getStatus() != AttemptStatus.CREATED
                && (live.getLastCheckedAt() == null || live.getLastCheckedAt().plus(CHECK_AFTER).isBefore(now))
                && live.getCreatedAt().plus(CHECK_AFTER).isBefore(now)) {
            orchestrator.requestCheck(live.getId(), live.getCheckCount());   // "safe refresh": a check, never a decision
        }
        return view(l, now);
    }

    public CheckoutApi.PhoneLookupResult lookupPhone(String token, String phone, String clientIp) {
        rateLimiter.check("checkout-lookup:" + clientIp, 30, 600);
        Loaded l = load(token);
        List<Route> routes = routes(l);
        if (routes.isEmpty()) {
            throw ApiException.unprocessable("no_payment_method", "No payment method is available");
        }
        Route route = routes.getFirst();
        String msisdn = normalise(phone, callingCode(route, l.intent().getCountry()));
        Optional<PaymentProvider.PhoneLookup> predicted = Optional.empty();
        try {
            predicted = registry.get(route.account().getProvider()).predict(route.account(), msisdn);
        } catch (PaymentProvider.ProviderUnavailableException e) {
            // prediction is a convenience: the payer still chooses the operator
        }
        String method = predicted.map(PaymentProvider.PhoneLookup::providerMethod)
                .filter(m -> routes.stream().anyMatch(r -> r.capability().getProviderMethod().equals(m))).orElse(null);
        return new CheckoutApi.PhoneLookupResult(predicted.map(PaymentProvider.PhoneLookup::msisdn).orElse(msisdn), method);
    }

    public CheckoutApi.Session start(String token, CheckoutApi.StartAttempt request, String clientIp) {
        String tokenHash = hasher.hash("checkout", token);
        rateLimiter.check("checkout-start:" + clientIp, 20, 600);
        rateLimiter.check("checkout-start-token:" + tokenHash, 8, 600);
        Loaded l = load(token);
        if (request == null || request.providerMethod() == null) {
            throw ApiException.unprocessable("method_required", "Choose a payment method");
        }
        Route route = routes(l).stream().filter(r -> r.capability().getProviderMethod().equals(request.providerMethod()))
                .findFirst().orElseThrow(() -> ApiException.unprocessable("method_not_available", "This payment method is not available"));
        String callingCode = callingCode(route, l.intent().getCountry());
        String msisdn = normalise(request.phoneNumber(), callingCode);
        UUID attemptId;
        try {
            attemptId = tx.execute(_ -> createAttempt(l.intent().getId(), route, msisdn, callingCode));
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("attempt_in_progress", "A payment attempt is already in progress");
        }
        orchestrator.submit(attemptId);          // synchronous: the payer sees the provider's answer immediately
        return view(load(token), clock.instant());
    }

    public CheckoutApi.Session cancel(String token, String clientIp) {
        rateLimiter.check("checkout-cancel:" + clientIp, 20, 600);
        Loaded l = load(token);
        tx.executeWithoutResult(_ -> {
            PaymentIntentEntity intent = intents.lockById(l.intent().getId()).orElseThrow();
            if (intent.getStatus() != PaymentStatus.CREATED
                    || attempts.findFirstByIntentIdAndStatusNotIn(intent.getId(), PaymentOrchestrator.FINAL).isPresent()) {
                throw ApiException.conflict("payment_not_cancellable", "This payment can no longer be cancelled");
            }
            PaymentStatus previous = intent.moveTo(PaymentStatus.CANCELLED, clock.instant());
            history.intent(intent.getId(), previous, PaymentStatus.CANCELLED, "cancelled by the payer", "payer");
            events.payment(intent, orchestrator.latestAttempt(intent.getId()), Events.PAYMENT_CANCELLED);
        });
        return view(load(token), clock.instant());
    }

    // -------------------------------------------------------------------------------------------- internals

    private UUID createAttempt(UUID intentId, Route route, String msisdn, String callingCode) {
        PaymentIntentEntity intent = intents.lockById(intentId).orElseThrow();
        Instant now = clock.instant();
        if (intent.getStatus() != PaymentStatus.CREATED) {
            throw new ApiException(409, "payment_not_payable", "This payment cannot be paid now", List.of(),
                    Map.of("status", intent.getStatus().name()));
        }
        if (intent.isExpiredAt(now)) {
            throw ApiException.conflict("payment_expired", "This payment link has expired");
        }
        if (intent.getAttemptCount() >= intent.getMaxAttempts()) {
            throw ApiException.conflict("attempts_exhausted", "Too many attempts for this payment");
        }
        PaymentAttemptEntity attempt = new PaymentAttemptEntity(Ids.next(now), intent.getId(), intent.nextAttemptNo(),
                route.account().getId(), route.account().getProvider(), route.capability().getMethod(),
                route.capability().getProviderMethod(), UUID.randomUUID(), cipher.encrypt(msisdn), hasher.hash("phone", msisdn),
                PhoneNumbers.mask(msisdn, callingCode), intent.getAmountMinor(), intent.getCurrency(), now);
        // if this instance stops before the provider call is recorded, the status check sweep finds the attempt:
        // NOT_FOUND after the grace period fails it, otherwise the provider's status is applied
        attempt.scheduleCheck(now.plus(props.checkout().notFoundGrace()));
        attempts.saveAndFlush(attempt);
        history.attempt(intent.getId(), attempt.getId(), null, AttemptStatus.CREATED, "started by the payer", "payer");
        PaymentStatus previous = intent.moveTo(PaymentStatus.PENDING, now);
        history.intent(intent.getId(), previous, PaymentStatus.PENDING, "attempt " + attempt.getAttemptNo() + " started", "payer");
        return attempt.getId();
    }

    private Loaded load(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{40,60}")) {
            throw ApiException.notFound("Payment");
        }
        String hash = hasher.hash("checkout", token);
        return tx.execute(_ -> {
            PaymentIntentEntity intent = intents.findByCheckoutTokenHash(hash).orElseThrow(() -> ApiException.notFound("Payment"));
            MerchantEntity merchant = merchants.findById(intent.getMerchantId()).orElseThrow();
            PaymentAttemptEntity live = attempts.findFirstByIntentIdAndStatusNotIn(intent.getId(), PaymentOrchestrator.FINAL).orElse(null);
            return new Loaded(intent, merchant, live, orchestrator.latestAttempt(intent.getId()));
        });
    }

    private List<Route> routes(Loaded l) {
        PaymentIntentEntity i = l.intent();
        return capabilities.collectionRoutes(i.getMerchantId(), i.getFlow(), i.getCountry(), i.getCurrency(), i.getAmountMinor());
    }

    private String callingCode(Route route, String country) {
        Optional<String> fromProvider = Optional.empty();
        try {
            fromProvider = registry.get(route.account().getProvider()).callingCode(route.account(), country);
        } catch (PaymentProvider.ProviderUnavailableException e) {
            // fall back to configuration
        }
        return fromProvider.or(() -> Optional.ofNullable(props.callingCodes().get(country)))
                .orElseThrow(() -> ApiException.unavailable("country_not_configured", "This country is not configured"));
    }

    private static String normalise(String phone, String callingCode) {
        try {
            return PhoneNumbers.normalise(phone, callingCode);
        } catch (IllegalArgumentException e) {
            throw new ApiException(422, "validation_failed", "The request is invalid",
                    List.of(new ApiException.FieldError("phoneNumber", "invalid", "Enter a mobile number of this country")), Map.of());
        }
    }

    private CheckoutApi.Session view(Loaded l, Instant now) {
        PaymentIntentEntity i = l.intent();
        PaymentStatus status = i.getStatus() == PaymentStatus.CREATED && i.isExpiredAt(now) ? PaymentStatus.EXPIRED : i.getStatus();
        List<CheckoutApi.Method> methods = new ArrayList<>();
        Map<String, PaymentProvider.MethodOption> options = new java.util.HashMap<>();
        String callingCode = props.callingCodes().get(i.getCountry());
        if (status == PaymentStatus.CREATED || l.live() != null) {
            for (Route route : routes(l)) {
                PaymentProvider provider = registry.get(route.account().getProvider());
                try {
                    callingCode = provider.callingCode(route.account(), i.getCountry()).orElse(callingCode);
                    for (PaymentProvider.MethodOption option : provider.collectionMethods(route.account(), i.getCountry(), i.getCurrency())) {
                        boolean inLimits = (option.minMinor() == null || i.getAmountMinor() >= option.minMinor())
                                && (option.maxMinor() == null || i.getAmountMinor() <= option.maxMinor());
                        if (option.providerMethod().equals(route.capability().getProviderMethod()) && inLimits
                                && option.availability() != PaymentProvider.Availability.CLOSED) {
                            options.put(option.providerMethod(), option);
                            methods.add(new CheckoutApi.Method(option.providerMethod(), option.displayName(), option.logoUrl(),
                                    option.availability().name()));
                        }
                    }
                } catch (PaymentProvider.ProviderUnavailableException e) {
                    // this provider is not reachable now: its methods are not offered
                }
            }
        }
        CheckoutApi.Attempt attempt = null;
        if (l.live() != null) {
            PaymentAttemptEntity a = l.live();
            PaymentProvider.MethodOption option = options.get(a.getProviderMethod());
            attempt = new CheckoutApi.Attempt(a.getStatus().name(), a.getProviderMethod(),
                    option == null ? a.getProviderMethod() : option.displayName(), a.getPhoneMasked(),
                    option == null ? List.of() : option.instructionsFr(), option == null ? List.of() : option.instructionsEn(),
                    a.getSubmittedAt());
        }
        CheckoutApi.Failure failure = l.live() == null && l.last() != null && l.last().getStatus() == AttemptStatus.FAILED
                ? new CheckoutApi.Failure(l.last().getFailureCode() == null ? "UNSPECIFIED_FAILURE" : l.last().getFailureCode()) : null;
        String prefilled = i.getCustomerPhoneCipher() == null || status != PaymentStatus.CREATED ? null
                : cipher.decrypt(i.getCustomerPhoneCipher());
        return new CheckoutApi.Session(status.name(), l.merchant().getDisplayName(), i.getExternalReference(), i.getDescription(),
                i.getAmountMinor(), i.getCurrency(), CurrencyRules.exponent(i.getCurrency()), i.getExpiresAt(),
                Math.max(0, i.getMaxAttempts() - i.getAttemptCount()), callingCode, prefilled, methods, attempt, failure,
                i.getReturnUrl(), i.getCancelUrl());
    }
}
