package com.globalunderscore.gupay.payment;

import com.globalunderscore.gupay.payment.PaymentEnums.*;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** One try with one provider. {@code providerRequestId} is the id sent to the provider (PawaPay depositId, UUIDv4). */
@Entity
@Table(name = "payment_attempt")
public class PaymentAttemptEntity {

    @Id
    private UUID id;
    @Column(name = "intent_id", nullable = false)
    private UUID intentId;
    @Column(name = "attempt_no", nullable = false)
    private int attemptNo;
    @Column(name = "provider_account_id", nullable = false)
    private UUID providerAccountId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Provider provider;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Method method;
    @Column(name = "provider_method", nullable = false)
    private String providerMethod;
    @Column(name = "provider_request_id", nullable = false, unique = true)
    private UUID providerRequestId;
    @Column(name = "provider_transaction_id")
    private String providerTransactionId;
    @Column(name = "phone_cipher")
    private String phoneCipher;
    @Column(name = "phone_hash")
    private String phoneHash;
    @Column(name = "phone_masked")
    private String phoneMasked;
    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;
    @Column(nullable = false)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AttemptStatus status;
    @Column(name = "provider_status")
    private String providerStatus;
    @Column(name = "failure_code")
    private String failureCode;
    @Column(name = "failure_message")
    private String failureMessage;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "submitted_at")
    private Instant submittedAt;
    @Column(name = "last_checked_at")
    private Instant lastCheckedAt;
    @Column(name = "next_check_at")
    private Instant nextCheckAt;
    @Column(name = "check_count", nullable = false)
    private int checkCount;
    @Column(name = "finalised_at")
    private Instant finalisedAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private int version;

    protected PaymentAttemptEntity() {
    }

    public PaymentAttemptEntity(UUID id, UUID intentId, int attemptNo, UUID providerAccountId, Provider provider, Method method,
                                String providerMethod, UUID providerRequestId, String phoneCipher, String phoneHash,
                                String phoneMasked, long amountMinor, String currency, Instant now) {
        this.id = id;
        this.intentId = intentId;
        this.attemptNo = attemptNo;
        this.providerAccountId = providerAccountId;
        this.provider = provider;
        this.method = method;
        this.providerMethod = providerMethod;
        this.providerRequestId = providerRequestId;
        this.phoneCipher = phoneCipher;
        this.phoneHash = phoneHash;
        this.phoneMasked = phoneMasked;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = AttemptStatus.CREATED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** @return the previous status */
    public AttemptStatus moveTo(AttemptStatus next, Instant now) {
        AttemptStatus previous = status;
        if (next == status) {
            return previous;
        }
        if (!status.canMoveTo(next)) {
            throw new IllegalStateException("attempt " + id + ": " + status + " -> " + next + " is not allowed");
        }
        status = next;
        updatedAt = now;
        if (next == AttemptStatus.SUBMITTED && submittedAt == null) {
            submittedAt = now;
        }
        if (next.isFinal()) {
            finalisedAt = now;
            nextCheckAt = null;
        }
        return previous;
    }

    public void recordProvider(String providerStatus, String providerTransactionId, String failureCode, String failureMessage) {
        if (providerStatus != null) {
            this.providerStatus = truncate(providerStatus, 40);
        }
        if (providerTransactionId != null && this.providerTransactionId == null) {
            this.providerTransactionId = truncate(providerTransactionId, 120);
        }
        if (failureCode != null) {
            this.failureCode = truncate(failureCode, 60);
            this.failureMessage = truncate(failureMessage, 300);
        }
    }

    public void checked(Instant now, Instant nextCheckAt) {
        this.lastCheckedAt = now;
        this.checkCount++;
        this.nextCheckAt = status.isFinal() ? null : nextCheckAt;
        this.updatedAt = now;
    }

    public void scheduleCheck(Instant at) {
        if (!status.isFinal()) {
            this.nextCheckAt = at;
        }
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    public UUID getId() { return id; }
    public UUID getIntentId() { return intentId; }
    public int getAttemptNo() { return attemptNo; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public Provider getProvider() { return provider; }
    public Method getMethod() { return method; }
    public String getProviderMethod() { return providerMethod; }
    public UUID getProviderRequestId() { return providerRequestId; }
    public String getProviderTransactionId() { return providerTransactionId; }
    public String getPhoneCipher() { return phoneCipher; }
    public String getPhoneHash() { return phoneHash; }
    public String getPhoneMasked() { return phoneMasked; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public AttemptStatus getStatus() { return status; }
    public String getProviderStatus() { return providerStatus; }
    public String getFailureCode() { return failureCode; }
    public String getFailureMessage() { return failureMessage; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Instant getLastCheckedAt() { return lastCheckedAt; }
    public Instant getNextCheckAt() { return nextCheckAt; }
    public int getCheckCount() { return checkCount; }
    public Instant getFinalisedAt() { return finalisedAt; }
    public int getVersion() { return version; }
}
