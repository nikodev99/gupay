package com.globalunderscore.gupay.client;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bodies of the GU Pay application API (v1) and of its webhooks (api version 2026-12-23). Records deserialise with
 * Jackson 2.12+ or 3 without annotations. Amounts are integers in minor units (XAF has no decimals).
 */
public final class GuPayModels {

    private GuPayModels() {
    }

    public static final String API_VERSION = "2026-12-23";

    /** Purposes accepted in phase 1. CLIENT_CHECKOUT is refused until collections for clients are enabled. */
    public static final String PURPOSE_SUBSCRIPTION = "GU_SUBSCRIPTION";
    public static final String PURPOSE_SOFTWARE_PURCHASE = "GU_SOFTWARE_PURCHASE";

    public static final String EVENT_PAYMENT_SUCCEEDED = "payment.succeeded";
    public static final String EVENT_PAYMENT_FAILED = "payment.failed";
    public static final String EVENT_PAYMENT_EXPIRED = "payment.expired";
    public static final String EVENT_PAYMENT_CANCELLED = "payment.cancelled";
    public static final String EVENT_REFUND_SUCCEEDED = "refund.succeeded";
    public static final String EVENT_REFUND_FAILED = "refund.failed";

    public record CreatePaymentIntent(String merchant, String purpose, String externalReference, long amountMinor, String currency,
                                      String country, String description, Customer customer, Integer expiresInMinutes,
                                      String returnUrl, String cancelUrl, Map<String, String> metadata) {
    }

    /** Only what the payment needs; {@code phoneNumber} optional (pre-fills the checkout). No other personal data. */
    public record Customer(String reference, String name, String phoneNumber) {
    }

    public record PaymentIntent(UUID id, String status, String merchant, String purpose, String externalReference, long amountMinor,
                                String currency, String country, String description, String customerReference, String checkoutUrl,
                                Instant expiresAt, Instant createdAt, Instant succeededAt, long refundedMinor, String provider,
                                String providerMethod, String providerTransactionId, String failureCode,
                                Map<String, String> metadata) {
    }

    public record PaymentList(List<PaymentIntent> items) {
    }

    public record CreateRefund(UUID paymentId, Long amountMinor, String reason) {
    }

    public record Refund(UUID id, UUID paymentId, String externalReference, String status, long amountMinor, String currency,
                         String reason, String failureCode, Instant createdAt, Instant finalisedAt) {
    }

    /** Webhook envelope; read {@code type} first, then map {@code data} to {@link PaymentData} or {@link RefundData}. */
    public record Event<T>(UUID id, String type, String apiVersion, Instant createdAt, String tenant, T data) {
    }

    public record PaymentData(UUID paymentId, String merchant, String purpose, String externalReference, String status,
                              long amountMinor, String currency, String customerReference, String provider, String providerMethod,
                              String providerTransactionId, Instant succeededAt, String failureCode, Map<String, String> metadata) {
    }

    public record RefundData(UUID refundId, UUID paymentId, String externalReference, String status, String paymentStatus,
                             long amountMinor, String currency, String reason, String failureCode, Instant finalisedAt) {
    }

    /** RFC 9457 problem returned by GU Pay. */
    public record Problem(String type, String title, int status, String detail, String code) {
    }
}
