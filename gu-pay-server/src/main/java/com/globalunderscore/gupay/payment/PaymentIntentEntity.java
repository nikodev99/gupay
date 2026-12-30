package com.globalunderscore.gupay.payment;

import com.globalunderscore.gupay.payment.PaymentEnums.*;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * GU Pay's record of a collection request. The invoice or order stays in the calling application; only its reference
 * is here. Status changes go through {@link #moveTo}, which enforces {@link PaymentStatus#canMoveTo}.
 */
@Entity
@Table(name = "payment_intent")
public class PaymentIntentEntity {

    @Id
    private UUID id;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Purpose purpose;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Flow flow;
    @Column(name = "external_reference", nullable = false)
    private String externalReference;
    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;
    @Column(nullable = false)
    private String currency;
    @Column(nullable = false)
    private String country;
    @Column(nullable = false)
    private String description;
    @Column(name = "customer_reference", nullable = false)
    private String customerReference;
    @Column(name = "customer_name")
    private String customerName;
    @Column(name = "customer_phone_cipher")
    private String customerPhoneCipher;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String metadata;
    @Column(name = "return_url")
    private String returnUrl;
    @Column(name = "cancel_url")
    private String cancelUrl;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;
    @Column(name = "checkout_token_hash", nullable = false, unique = true)
    private String checkoutTokenHash;
    @Column(name = "checkout_token_cipher", nullable = false)
    private String checkoutTokenCipher;
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;
    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;
    @Column(name = "captured_minor", nullable = false)
    private long capturedMinor;
    @Column(name = "refunded_minor", nullable = false)
    private long refundedMinor;
    @Column(name = "expected_fee_minor")
    private Long expectedFeeMinor;
    @Column(name = "actual_fee_minor")
    private Long actualFeeMinor;
    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;
    @Column(name = "request_hash", nullable = false)
    private String requestHash;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "succeeded_at")
    private Instant succeededAt;
    @Column(name = "finalised_at")
    private Instant finalisedAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private int version;

    protected PaymentIntentEntity() {
    }

    @SuppressWarnings("java:S107")
    public PaymentIntentEntity(UUID id, UUID tenantId, UUID merchantId, Purpose purpose, String externalReference, long amountMinor,
                               String currency, String country, String description, String customerReference,
                               String customerName, String customerPhoneCipher, String metadataJson, String returnUrl,
                               String cancelUrl, String checkoutTokenHash, String checkoutTokenCipher, int maxAttempts,
                               String idempotencyKey, String requestHash, Instant now, Instant expiresAt) {
        this.id = id;
        this.tenantId = tenantId;
        this.merchantId = merchantId;
        this.purpose = purpose;
        this.flow = purpose.flow();
        this.externalReference = externalReference;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.country = country;
        this.description = description;
        this.customerReference = customerReference;
        this.customerName = customerName;
        this.customerPhoneCipher = customerPhoneCipher;
        this.metadata = metadataJson;
        this.returnUrl = returnUrl;
        this.cancelUrl = cancelUrl;
        this.status = PaymentStatus.CREATED;
        this.checkoutTokenHash = checkoutTokenHash;
        this.checkoutTokenCipher = checkoutTokenCipher;
        this.maxAttempts = maxAttempts;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.createdAt = now;
        this.updatedAt = now;
        this.expiresAt = expiresAt;
    }

    /** @return the previous status */
    public PaymentStatus moveTo(PaymentStatus next, Instant now) {
        PaymentStatus previous = status;
        if (next == status) {
            return previous;
        }
        if (!status.canMoveTo(next)) {
            throw new IllegalStateException("payment " + id + ": " + status + " -> " + next + " is not allowed");
        }
        if (next == PaymentStatus.SUCCEEDED && succeededAt == null) {
            throw new IllegalStateException("use markSucceeded");
        }
        status = next;
        updatedAt = now;
        if (next.isTerminal() || next == PaymentStatus.SUCCEEDED) {
            finalisedAt = finalisedAt == null ? now : finalisedAt;
        }
        return previous;
    }

    public PaymentStatus markSucceeded(Instant now, Long expectedFeeMinor) {
        this.succeededAt = now;
        this.capturedMinor = amountMinor;
        this.expectedFeeMinor = expectedFeeMinor;
        return moveTo(PaymentStatus.SUCCEEDED, now);
    }

    public int nextAttemptNo() {
        attemptCount++;
        return attemptCount;
    }

    public boolean isExpiredAt(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public void setRefunded(long refundedMinor, Instant now) {
        this.refundedMinor = refundedMinor;
        this.updatedAt = now;
    }

    public void setActualFee(long feeMinor, Instant now) {
        this.actualFeeMinor = feeMinor;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getMerchantId() { return merchantId; }
    public Purpose getPurpose() { return purpose; }
    public Flow getFlow() { return flow; }
    public String getExternalReference() { return externalReference; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public String getCountry() { return country; }
    public String getDescription() { return description; }
    public String getCustomerReference() { return customerReference; }
    public String getCustomerName() { return customerName; }
    public String getCustomerPhoneCipher() { return customerPhoneCipher; }
    public String getMetadata() { return metadata; }
    public String getReturnUrl() { return returnUrl; }
    public String getCancelUrl() { return cancelUrl; }
    public PaymentStatus getStatus() { return status; }
    public String getCheckoutTokenCipher() { return checkoutTokenCipher; }
    public int getAttemptCount() { return attemptCount; }
    public int getMaxAttempts() { return maxAttempts; }
    public long getCapturedMinor() { return capturedMinor; }
    public long getRefundedMinor() { return refundedMinor; }
    public Long getExpectedFeeMinor() { return expectedFeeMinor; }
    public Long getActualFeeMinor() { return actualFeeMinor; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getSucceededAt() { return succeededAt; }
    public Instant getFinalisedAt() { return finalisedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public int getVersion() { return version; }
}
