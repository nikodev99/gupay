package com.globalunderscore.gupay.refund;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** A refund: its own transaction, linked to the attempt that collected the money. Never a payout to someone else. */
@Entity
@Table(name = "refund")
public class RefundEntity {

    public enum Channel { API, ADMIN }

    @Id
    private UUID id;
    @Column(name = "intent_id", nullable = false)
    private UUID intentId;
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;
    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;
    @Column(nullable = false)
    private String currency;
    @Column(nullable = false)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RefundStatus status;
    @Column(name = "provider_request_id", nullable = false, unique = true)
    private UUID providerRequestId;
    @Column(name = "provider_transaction_id")
    private String providerTransactionId;
    @Column(name = "provider_status")
    private String providerStatus;
    @Column(name = "failure_code")
    private String failureCode;
    @Column(name = "failure_message")
    private String failureMessage;
    @Column(nullable = false)
    private boolean manual;
    @Column(name = "manual_reference")
    private String manualReference;
    @Column(name = "manual_evidence")
    private String manualEvidence;
    @Column(name = "requested_by", nullable = false)
    private String requestedBy;
    @Enumerated(EnumType.STRING)
    @Column(name = "requested_via", nullable = false)
    private Channel requestedVia;
    @Column(name = "approved_by")
    private String approvedBy;
    @Column(name = "approved_at")
    private Instant approvedAt;
    @Column(name = "rejected_by")
    private String rejectedBy;
    @Column(name = "rejection_reason")
    private String rejectionReason;
    @Column(name = "idempotency_key")
    private String idempotencyKey;
    @Column(name = "request_hash")
    private String requestHash;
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

    protected RefundEntity() {
    }

    public RefundEntity(UUID id, UUID intentId, UUID attemptId, UUID tenantId, UUID merchantId, long amountMinor, String currency,
                        String reason, RefundStatus initial, UUID providerRequestId, String requestedBy, Channel requestedVia,
                        String idempotencyKey, String requestHash, Instant now) {
        this.id = id;
        this.intentId = intentId;
        this.attemptId = attemptId;
        this.tenantId = tenantId;
        this.merchantId = merchantId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.reason = reason;
        this.status = initial;
        this.providerRequestId = providerRequestId;
        this.requestedBy = requestedBy;
        this.requestedVia = requestedVia;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public RefundStatus moveTo(RefundStatus next, Instant now) {
        RefundStatus previous = status;
        if (next == status) {
            return previous;
        }
        if (!status.canMoveTo(next)) {
            throw new IllegalStateException("refund " + id + ": " + status + " -> " + next + " is not allowed");
        }
        status = next;
        updatedAt = now;
        if (next == RefundStatus.SUBMITTED && submittedAt == null) {
            submittedAt = now;
        }
        if (next.isFinal()) {
            finalisedAt = now;
            nextCheckAt = null;
        }
        return previous;
    }

    public void approve(String by, Instant now) {
        if (by.equals(requestedBy)) {
            throw new IllegalStateException("four eyes: the requester cannot approve");
        }
        moveTo(RefundStatus.APPROVED, now);
        approvedBy = by;
        approvedAt = now;
    }

    public void reject(String by, String reason, Instant now) {
        moveTo(RefundStatus.REJECTED, now);
        rejectedBy = by;
        rejectionReason = reason;
    }

    public void completeManually(String reference, String evidence, Instant now) {
        manual = true;
        manualReference = reference;
        manualEvidence = evidence;
        moveTo(RefundStatus.SUCCEEDED, now);
    }

    public void recordProvider(String providerStatus, String providerTransactionId, String failureCode, String failureMessage) {
        if (providerStatus != null) {
            this.providerStatus = providerStatus.length() > 40 ? providerStatus.substring(0, 40) : providerStatus;
        }
        if (providerTransactionId != null && this.providerTransactionId == null) {
            this.providerTransactionId = providerTransactionId;
        }
        if (failureCode != null) {
            this.failureCode = failureCode.length() > 60 ? failureCode.substring(0, 60) : failureCode;
            this.failureMessage = failureMessage == null || failureMessage.length() <= 300 ? failureMessage
                    : failureMessage.substring(0, 300);
        }
    }

    public void checked(Instant now, Instant next) {
        lastCheckedAt = now;
        checkCount++;
        nextCheckAt = status.isFinal() ? null : next;
        updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getIntentId() { return intentId; }
    public UUID getAttemptId() { return attemptId; }
    public UUID getTenantId() { return tenantId; }
    public UUID getMerchantId() { return merchantId; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public String getReason() { return reason; }
    public RefundStatus getStatus() { return status; }
    public UUID getProviderRequestId() { return providerRequestId; }
    public String getProviderTransactionId() { return providerTransactionId; }
    public String getProviderStatus() { return providerStatus; }
    public String getFailureCode() { return failureCode; }
    public String getFailureMessage() { return failureMessage; }
    public boolean isManual() { return manual; }
    public String getManualReference() { return manualReference; }
    public String getManualEvidence() { return manualEvidence; }
    public String getRequestedBy() { return requestedBy; }
    public Channel getRequestedVia() { return requestedVia; }
    public String getApprovedBy() { return approvedBy; }
    public Instant getApprovedAt() { return approvedAt; }
    public String getRejectedBy() { return rejectedBy; }
    public String getRejectionReason() { return rejectionReason; }
    public String getRequestHash() { return requestHash; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Instant getNextCheckAt() { return nextCheckAt; }
    public int getCheckCount() { return checkCount; }
    public Instant getFinalisedAt() { return finalisedAt; }
    public int getVersion() { return version; }
}
