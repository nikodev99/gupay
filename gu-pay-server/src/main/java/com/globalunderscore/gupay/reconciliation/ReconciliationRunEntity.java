package com.globalunderscore.gupay.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_run")
public class ReconciliationRunEntity {

    public enum Status { RUNNING, COMPLETED, FAILED }

    @Id
    private UUID id;
    @Column(name = "provider_account_id", nullable = false)
    private UUID providerAccountId;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "checked_count", nullable = false)
    private int checkedCount;
    @Column(name = "matched_count", nullable = false)
    private int matchedCount;
    @Column(name = "exception_count", nullable = false)
    private int exceptionCount;
    @Column(name = "started_at", nullable = false)
    private Instant startedAt;
    @Column(name = "finished_at")
    private Instant finishedAt;
    @Column(name = "triggered_by", nullable = false)
    private String triggeredBy;
    @Column
    private String error;
    @Version
    private int version;

    protected ReconciliationRunEntity() {
    }

    public ReconciliationRunEntity(UUID id, UUID providerAccountId, LocalDate businessDate, String triggeredBy, Instant now) {
        this.id = id;
        this.providerAccountId = providerAccountId;
        this.businessDate = businessDate;
        this.status = Status.RUNNING;
        this.triggeredBy = triggeredBy;
        this.startedAt = now;
    }

    public void finish(int checked, int matched, int exceptions, Instant now) {
        status = Status.COMPLETED;
        checkedCount = checked;
        matchedCount = matched;
        exceptionCount = exceptions;
        finishedAt = now;
    }

    public void fail(String error, Instant now) {
        status = Status.FAILED;
        this.error = error == null || error.length() <= 300 ? error : error.substring(0, 300);
        finishedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public LocalDate getBusinessDate() { return businessDate; }
    public Status getStatus() { return status; }
    public int getCheckedCount() { return checkedCount; }
    public int getMatchedCount() { return matchedCount; }
    public int getExceptionCount() { return exceptionCount; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public String getTriggeredBy() { return triggeredBy; }
    public String getError() { return error; }
}
