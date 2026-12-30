package com.globalunderscore.gupay.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "statement_line")
public class StatementLineEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "import_id", nullable = false)
    private UUID importId;
    @Column(name = "line_no", nullable = false)
    private int lineNo;
    @Column(nullable = false)
    private String operation;
    @Column(name = "provider_request_id")
    private UUID providerRequestId;
    @Column(name = "provider_transaction_id")
    private String providerTransactionId;
    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;
    @Column(name = "fee_minor", nullable = false)
    private long feeMinor;
    @Column(nullable = false)
    private String currency;
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
    @Column(name = "match_status", nullable = false)
    private String matchStatus;
    @Column(name = "matched_attempt_id")
    private UUID matchedAttemptId;
    @Column(name = "matched_refund_id")
    private UUID matchedRefundId;

    protected StatementLineEntity() {
    }

    public StatementLineEntity(UUID importId, StatementMatcher.Outcome outcome) {
        StatementMatcher.Line line = outcome.line();
        this.importId = importId;
        this.lineNo = line.lineNo();
        this.operation = line.operation().name();
        this.providerRequestId = line.providerRequestId();
        this.providerTransactionId = line.providerTransactionId();
        this.amountMinor = line.amountMinor();
        this.feeMinor = line.feeMinor();
        this.currency = line.currency();
        this.occurredAt = line.occurredAt();
        this.matchStatus = outcome.status().name();
        if (outcome.known() != null) {
            if (outcome.known().refund()) {
                this.matchedRefundId = outcome.known().id();
            } else {
                this.matchedAttemptId = outcome.known().id();
            }
        }
    }

    public Long getId() { return id; }
    public UUID getImportId() { return importId; }
    public int getLineNo() { return lineNo; }
    public String getOperation() { return operation; }
    public UUID getProviderRequestId() { return providerRequestId; }
    public String getProviderTransactionId() { return providerTransactionId; }
    public long getAmountMinor() { return amountMinor; }
    public long getFeeMinor() { return feeMinor; }
    public String getCurrency() { return currency; }
    public Instant getOccurredAt() { return occurredAt; }
    public String getMatchStatus() { return matchStatus; }
    public UUID getMatchedAttemptId() { return matchedAttemptId; }
    public UUID getMatchedRefundId() { return matchedRefundId; }
}
