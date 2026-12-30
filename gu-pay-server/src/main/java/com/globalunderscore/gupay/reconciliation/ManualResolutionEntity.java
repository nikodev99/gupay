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

/** Manual final status of a stuck attempt: maker-checker, reason and evidence. Provider verification wins over it. */
@Entity
@Table(name = "manual_resolution")
public class ManualResolutionEntity {

    public enum Target { SUCCEEDED, FAILED }

    public enum Status { PENDING, APPLIED, REJECTED, SUPERSEDED }

    @Id
    private UUID id;
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;
    @Enumerated(EnumType.STRING)
    @Column(name = "target_status", nullable = false)
    private Target targetStatus;
    @Column(name = "provider_transaction_id")
    private String providerTransactionId;
    @Column(nullable = false)
    private String reason;
    @Column(name = "evidence_reference", nullable = false)
    private String evidenceReference;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "requested_by", nullable = false)
    private String requestedBy;
    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;
    @Column(name = "decided_by")
    private String decidedBy;
    @Column(name = "decided_at")
    private Instant decidedAt;
    @Column(name = "decision_note")
    private String decisionNote;
    @Version
    private int version;

    protected ManualResolutionEntity() {
    }

    public ManualResolutionEntity(UUID id, UUID attemptId, Target targetStatus, String providerTransactionId, String reason,
                                  String evidenceReference, String requestedBy, Instant now) {
        this.id = id;
        this.attemptId = attemptId;
        this.targetStatus = targetStatus;
        this.providerTransactionId = providerTransactionId;
        this.reason = reason;
        this.evidenceReference = evidenceReference;
        this.status = Status.PENDING;
        this.requestedBy = requestedBy;
        this.requestedAt = now;
    }

    public void decide(Status outcome, String by, String note, Instant now) {
        if (status != Status.PENDING) {
            throw new IllegalStateException("resolution already decided");
        }
        if (by != null && by.equals(requestedBy)) {
            throw new IllegalStateException("four eyes: the requester cannot decide");
        }
        status = outcome;
        decidedBy = by;
        decidedAt = now;
        decisionNote = note;
    }

    public UUID getId() { return id; }
    public UUID getAttemptId() { return attemptId; }
    public Target getTargetStatus() { return targetStatus; }
    public String getProviderTransactionId() { return providerTransactionId; }
    public String getReason() { return reason; }
    public String getEvidenceReference() { return evidenceReference; }
    public Status getStatus() { return status; }
    public String getRequestedBy() { return requestedBy; }
    public Instant getRequestedAt() { return requestedAt; }
    public String getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionNote() { return decisionNote; }
}
