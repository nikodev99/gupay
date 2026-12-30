package com.globalunderscore.gupay.webhook;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Application webhook payloads (also returned by GET /v1/payment-intents/{id}). Contract shared with gu-pay-client:
 * fields are only ever added, never renamed or removed, within one {@link #API_VERSION}.
 */
public final class Events {

    public static final String API_VERSION = "2026-12-23";

    public static final String PAYMENT_SUCCEEDED = "payment.succeeded";
    public static final String PAYMENT_FAILED = "payment.failed";
    public static final String PAYMENT_EXPIRED = "payment.expired";
    public static final String PAYMENT_CANCELLED = "payment.cancelled";
    public static final String REFUND_SUCCEEDED = "refund.succeeded";
    public static final String REFUND_FAILED = "refund.failed";

    private Events() {
    }

    public record Envelope(UUID id, String type, String apiVersion, Instant createdAt, String tenant, Object data) {
    }

    public record PaymentData(UUID paymentId, String merchant, String purpose, String externalReference, String status,
                              long amountMinor, String currency, String customerReference, String provider,
                              String providerMethod, String providerTransactionId, Instant succeededAt, String failureCode,
                              Map<String, String> metadata) {
    }

    public record RefundData(UUID refundId, UUID paymentId, String externalReference, String status, String paymentStatus,
                             long amountMinor, String currency, String reason, String failureCode, Instant finalisedAt) {
    }
}
