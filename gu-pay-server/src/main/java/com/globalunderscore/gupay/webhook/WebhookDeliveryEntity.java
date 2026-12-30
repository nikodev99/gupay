package com.globalunderscore.gupay.webhook;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Delivery of one event to one endpoint, retried with backoff until DELIVERED or FAILED. */
@Entity
@Table(name = "webhook_delivery")
public class WebhookDeliveryEntity {

    public enum Status { PENDING, DELIVERED, FAILED }

    @Id
    private UUID id;
    @Column(name = "event_id", nullable = false)
    private UUID eventId;
    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;
    @Column(name = "lease_until")
    private Instant leaseUntil;
    @Column(name = "last_status_code")
    private Integer lastStatusCode;
    @Column(name = "last_error")
    private String lastError;
    @Column(name = "delivered_at")
    private Instant deliveredAt;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private int version;

    protected WebhookDeliveryEntity() {
    }

    public WebhookDeliveryEntity(UUID id, UUID eventId, UUID endpointId, Instant now) {
        this.id = id;
        this.eventId = eventId;
        this.endpointId = endpointId;
        this.status = Status.PENDING;
        this.nextAttemptAt = now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Claims the delivery for one sender; false when it is not due or another sender holds it. */
    public boolean claim(Instant now, Duration lease) {
        if (status != Status.PENDING || nextAttemptAt.isAfter(now) || (leaseUntil != null && leaseUntil.isAfter(now))) {
            return false;
        }
        leaseUntil = now.plus(lease);
        attemptCount++;
        updatedAt = now;
        return true;
    }

    public void delivered(int statusCode, Instant now) {
        status = Status.DELIVERED;
        deliveredAt = now;
        lastStatusCode = statusCode;
        lastError = null;
        leaseUntil = null;
        nextAttemptAt = null;
        updatedAt = now;
    }

    public void failedAttempt(Integer statusCode, String error, Instant nextAttempt, Instant now) {
        lastStatusCode = statusCode;
        lastError = error == null || error.length() <= 300 ? error : error.substring(0, 300);
        leaseUntil = null;
        if (nextAttempt == null) {
            status = Status.FAILED;
            nextAttemptAt = null;
        } else {
            nextAttemptAt = nextAttempt;
        }
        updatedAt = now;
    }

    /** Admin replay of a FAILED delivery: pending again, now, with a fresh retry budget counted from here. */
    public void reopen(Instant now) {
        status = Status.PENDING;
        nextAttemptAt = now;
        leaseUntil = null;
        updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getEventId() { return eventId; }
    public UUID getEndpointId() { return endpointId; }
    public Status getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public Integer getLastStatusCode() { return lastStatusCode; }
    public String getLastError() { return lastError; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public Instant getCreatedAt() { return createdAt; }
}
