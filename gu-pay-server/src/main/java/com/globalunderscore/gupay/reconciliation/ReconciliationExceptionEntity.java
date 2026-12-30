package com.globalunderscore.gupay.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** An item of the exceptions queue. Closed with a note by a person, never deleted. */
@Entity
@Table(name = "reconciliation_exception")
public class ReconciliationExceptionEntity {

    public enum Status { OPEN, RESOLVED, DISMISSED }

    @Id
    private UUID id;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ExceptionType type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ExceptionType.Severity severity;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "dedup_key", nullable = false)
    private String dedupKey;
    @Column(name = "provider_account_id")
    private UUID providerAccountId;
    @Column(name = "intent_id")
    private UUID intentId;
    @Column(name = "attempt_id")
    private UUID attemptId;
    @Column(name = "refund_id")
    private UUID refundId;
    @Column(name = "provider_reference")
    private String providerReference;
    @Column(name = "expected_minor")
    private Long expectedMinor;
    @Column(name = "actual_minor")
    private Long actualMinor;
    @Column
    private String currency;
    @Column(nullable = false)
    private String detail;
    @Column(name = "run_id")
    private UUID runId;
    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;
    @Column(name = "resolved_at")
    private Instant resolvedAt;
    @Column(name = "resolved_by")
    private String resolvedBy;
    @Column(name = "resolution_note")
    private String resolutionNote;
    @Version
    private int version;

    protected ReconciliationExceptionEntity() {
    }

    public ReconciliationExceptionEntity(UUID id, ExceptionType type, String dedupKey, UUID providerAccountId, UUID intentId,
                                         UUID attemptId, UUID refundId, String providerReference, Long expectedMinor,
                                         Long actualMinor, String currency, String detail, UUID runId, Instant now) {
        this.id = id;
        this.type = type;
        this.severity = type.severity();
        this.status = Status.OPEN;
        this.dedupKey = dedupKey.length() > 200 ? dedupKey.substring(0, 200) : dedupKey;
        this.providerAccountId = providerAccountId;
        this.intentId = intentId;
        this.attemptId = attemptId;
        this.refundId = refundId;
        this.providerReference = providerReference;
        this.expectedMinor = expectedMinor;
        this.actualMinor = actualMinor;
        this.currency = currency;
        this.detail = detail.length() > 500 ? detail.substring(0, 500) : detail;
        this.runId = runId;
        this.detectedAt = now;
    }

    public void close(Status outcome, String by, String note, Instant now) {
        if (status != Status.OPEN || outcome == Status.OPEN) {
            throw new IllegalStateException("exception already closed");
        }
        status = outcome;
        resolvedBy = by;
        resolutionNote = note;
        resolvedAt = now;
    }

    public UUID getId() { return id; }
    public ExceptionType getType() { return type; }
    public ExceptionType.Severity getSeverity() { return severity; }
    public Status getStatus() { return status; }
    public String getDedupKey() { return dedupKey; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public UUID getIntentId() { return intentId; }
    public UUID getAttemptId() { return attemptId; }
    public UUID getRefundId() { return refundId; }
    public String getProviderReference() { return providerReference; }
    public Long getExpectedMinor() { return expectedMinor; }
    public Long getActualMinor() { return actualMinor; }
    public String getCurrency() { return currency; }
    public String getDetail() { return detail; }
    public UUID getRunId() { return runId; }
    public Instant getDetectedAt() { return detectedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public String getResolvedBy() { return resolvedBy; }
    public String getResolutionNote() { return resolutionNote; }
    public int getVersion() { return version; }
}
