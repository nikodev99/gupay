package com.globalunderscore.gupay.payment.api;

import java.time.Instant;
import java.util.List;

/** Bodies of the public checkout API used by the GU Pay checkout page. No internal id, no provider credential. */
public final class CheckoutApi {

    private CheckoutApi() {
    }

    public record Session(String status, String merchantName, String reference, String description, long amountMinor,
                          String currency, int currencyExponent, Instant expiresAt, int attemptsRemaining,
                          String callingCode, String prefilledPhone, List<Method> methods, Attempt attempt, Failure lastFailure,
                          String returnUrl, String cancelUrl) {
    }

    public record Method(String providerMethod, String displayName, String logoUrl, String availability) {
    }

    public record Attempt(String status, String providerMethod, String providerName, String phoneMasked,
                          List<String> instructionsFr, List<String> instructionsEn, Instant submittedAt) {
    }

    /** {@code code}: provider failure code (PAYMENT_NOT_APPROVED, INSUFFICIENT_BALANCE...); the page words it. */
    public record Failure(String code) {
    }

    public record StartAttempt(String providerMethod, String phoneNumber) {
    }

    public record PhoneLookup(String phoneNumber) {
    }

    public record PhoneLookupResult(String phoneNumber, String predictedProviderMethod) {
    }
}
