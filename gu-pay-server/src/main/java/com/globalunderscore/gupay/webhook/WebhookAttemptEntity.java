package com.globalunderscore.gupay.webhook;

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
@Table(name = "webhook_attempt")
public class WebhookAttemptEntity {

    public enum Outcome { SUCCESS, HTTP_ERROR, NETWORK_ERROR, BLOCKED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "delivery_id", nullable = false)
    private UUID deliveryId;
    @Column(name = "attempt_no", nullable = false)
    private int attemptNo;
    @Column(name = "started_at", nullable = false)
    private Instant startedAt;
    @Column(name = "duration_ms", nullable = false)
    private int durationMs;
    @Column(nullable = false)
    private String outcome;
    @Column(name = "status_code")
    private Integer statusCode;
    @Column(name = "response_excerpt")
    private String responseExcerpt;
    @Column
    private String error;
    @Column(name = "triggered_by", nullable = false)
    private String triggeredBy;
    @Column(name = "replay_reason")
    private String replayReason;

    protected WebhookAttemptEntity() {
    }

    public WebhookAttemptEntity(UUID deliveryId, int attemptNo, Instant startedAt, int durationMs, Outcome outcome,
                                Integer statusCode, String responseExcerpt, String error, String triggeredBy, String replayReason) {
        this.deliveryId = deliveryId;
        this.attemptNo = attemptNo;
        this.startedAt = startedAt;
        this.durationMs = durationMs;
        this.outcome = outcome.name();
        this.statusCode = statusCode;
        this.responseExcerpt = responseExcerpt;
        this.error = error == null || error.length() <= 300 ? error : error.substring(0, 300);
        this.triggeredBy = triggeredBy;
        this.replayReason = replayReason;
    }

    public Long getId() { return id; }
    public UUID getDeliveryId() { return deliveryId; }
    public int getAttemptNo() { return attemptNo; }
    public Instant getStartedAt() { return startedAt; }
    public int getDurationMs() { return durationMs; }
    public String getOutcome() { return outcome; }
    public Integer getStatusCode() { return statusCode; }
    public String getResponseExcerpt() { return responseExcerpt; }
    public String getError() { return error; }
    public String getTriggeredBy() { return triggeredBy; }
    public String getReplayReason() { return replayReason; }
}
