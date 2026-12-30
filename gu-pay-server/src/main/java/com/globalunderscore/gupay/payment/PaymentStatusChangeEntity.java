package com.globalunderscore.gupay.payment;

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
@Table(name = "payment_status_change")
public class PaymentStatusChangeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "intent_id", nullable = false)
    private UUID intentId;
    @Column(name = "attempt_id")
    private UUID attemptId;
    @Column(name = "from_status")
    private String fromStatus;
    @Column(name = "to_status", nullable = false)
    private String toStatus;
    @Column(nullable = false)
    private String reason;
    @Column(nullable = false)
    private String actor;
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected PaymentStatusChangeEntity() {
    }

    public PaymentStatusChangeEntity(UUID intentId, UUID attemptId, String fromStatus, String toStatus, String reason, String actor,
                                     Instant occurredAt) {
        this.intentId = intentId;
        this.attemptId = attemptId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.reason = reason.length() > 300 ? reason.substring(0, 300) : reason;
        this.actor = actor;
        this.occurredAt = occurredAt;
    }

    public Long getId() { return id; }
    public UUID getIntentId() { return intentId; }
    public UUID getAttemptId() { return attemptId; }
    public String getFromStatus() { return fromStatus; }
    public String getToStatus() { return toStatus; }
    public String getReason() { return reason; }
    public String getActor() { return actor; }
    public Instant getOccurredAt() { return occurredAt; }
}
