package com.globalunderscore.gupay.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** Signing secret of an endpoint, encrypted. RETIRING secrets keep signing until {@code retireAt} (rotation overlap). */
@Entity
@Table(name = "webhook_secret")
public class WebhookSecretEntity {

    public enum Status { ACTIVE, RETIRING, RETIRED }

    @Id
    private UUID id;
    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;
    @Column(name = "secret_no", nullable = false)
    private int secretNo;
    @Column(name = "secret_cipher", nullable = false)
    private String secretCipher;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "retire_at")
    private Instant retireAt;
    @Version
    private int version;

    protected WebhookSecretEntity() {
    }

    public WebhookSecretEntity(UUID id, UUID endpointId, int secretNo, String secretCipher, Instant now) {
        this.id = id;
        this.endpointId = endpointId;
        this.secretNo = secretNo;
        this.secretCipher = secretCipher;
        this.status = Status.ACTIVE;
        this.createdAt = now;
    }

    public void startRetiring(Instant retireAt) {
        this.status = Status.RETIRING;
        this.retireAt = retireAt;
    }

    public void retire() {
        this.status = Status.RETIRED;
    }

    /** Still used to sign at {@code now}. */
    public boolean signsAt(Instant now) {
        return status == Status.ACTIVE || (status == Status.RETIRING && now.isBefore(retireAt));
    }

    public UUID getId() { return id; }
    public UUID getEndpointId() { return endpointId; }
    public int getSecretNo() { return secretNo; }
    public String getSecretCipher() { return secretCipher; }
    public Status getStatus() { return status; }
    public Instant getRetireAt() { return retireAt; }
    public Instant getCreatedAt() { return createdAt; }
}
