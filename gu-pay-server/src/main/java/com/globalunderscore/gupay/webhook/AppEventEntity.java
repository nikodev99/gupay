package com.globalunderscore.gupay.webhook;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Outbox row: an event for an application, written in the transaction of the change it announces. */
@Entity
@Immutable
@Table(name = "app_event")
public class AppEventEntity {

    @Id
    private UUID id;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false)
    private String type;
    @Column(name = "subject_type", nullable = false)
    private String subjectType;
    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;
    @Column(nullable = false)
    private String payload;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AppEventEntity() {
    }

    public AppEventEntity(UUID id, UUID tenantId, String type, String subjectType, UUID subjectId, String payload, Instant createdAt) {
        this.id = id;
        this.tenantId = tenantId;
        this.type = type;
        this.subjectType = subjectType;
        this.subjectId = subjectId;
        this.payload = payload;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public String getType() { return type; }
    public String getSubjectType() { return subjectType; }
    public UUID getSubjectId() { return subjectId; }
    public String getPayload() { return payload; }
    public Instant getCreatedAt() { return createdAt; }
}
