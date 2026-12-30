package com.globalunderscore.gupay.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One privileged action of the admin console. Never modified, never deleted (database trigger). */
@Entity
@Immutable
@Table(name = "admin_audit")
public class AdminAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "actor_subject", nullable = false)
    private String actorSubject;
    @Column(name = "actor_name")
    private String actorName;
    @Column(name = "actor_roles", nullable = false)
    private String actorRoles;
    @Column(nullable = false)
    private String action;
    @Column(name = "target_type", nullable = false)
    private String targetType;
    @Column(name = "target_id", nullable = false)
    private String targetId;
    @Column
    private String reason;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String details;
    @Column(name = "client_ip")
    private String clientIp;
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected AdminAuditEntity() {
    }

    public AdminAuditEntity(String actorSubject, String actorName, String actorRoles, String action, String targetType,
                            String targetId, String reason, String details, String clientIp, Instant occurredAt) {
        this.actorSubject = actorSubject;
        this.actorName = actorName;
        this.actorRoles = actorRoles;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.reason = reason;
        this.details = details;
        this.clientIp = clientIp;
        this.occurredAt = occurredAt;
    }

    public Long getId() {
        return id;
    }

    public String getActorSubject() {
        return actorSubject;
    }

    public String getActorName() {
        return actorName;
    }

    public String getActorRoles() {
        return actorRoles;
    }

    public String getAction() {
        return action;
    }

    public String getTargetType() {
        return targetType;
    }

    public String getTargetId() {
        return targetId;
    }

    public String getReason() {
        return reason;
    }

    public String getDetails() {
        return details;
    }

    public String getClientIp() {
        return clientIp;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
