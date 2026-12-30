package com.globalunderscore.gupay.payment.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Request and response bodies of the application API (/v1). Amounts are integers in minor units. */
public final class PaymentApi {

    private PaymentApi() {
    }

    public record CreatePaymentIntent(String merchant, String purpose, String externalReference, Long amountMinor, String currency,
                                      String country, String description, Customer customer, Integer expiresInMinutes,
                                      String returnUrl, String cancelUrl, Map<String, String> metadata) {
    }

    /** Only what the payment needs. {@code phoneNumber} optional: pre-fills the checkout (stored encrypted). */
    public record Customer(String reference, String name, String phoneNumber) {
    }

    public record PaymentIntentView(UUID id, String status, String merchant, String purpose, String externalReference,
                                    long amountMinor, String currency, String country, String description,
                                    String customerReference, String checkoutUrl, Instant expiresAt, Instant createdAt,
                                    Instant succeededAt, long refundedMinor, String provider, String providerMethod,
                                    String providerTransactionId, String failureCode, Map<String, String> metadata) {
    }

    public record CreateRefund(UUID paymentId, Long amountMinor, String reason) {
    }

    public record RefundView(UUID id, UUID paymentId, String externalReference, String status, long amountMinor, String currency,
                             String reason, String failureCode, Instant createdAt, Instant finalisedAt) {
    }

    public record PaymentList(List<PaymentIntentView> items) {
    }
}
