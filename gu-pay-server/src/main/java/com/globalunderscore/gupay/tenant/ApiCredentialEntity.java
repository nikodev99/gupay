package com.globalunderscore.gupay.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** API key of an application. Only the HMAC of the secret part is stored. */
@Entity
@Table(name = "api_credential")
public class ApiCredentialEntity {

    public enum Status { ACTIVE, REVOKED }

    /** Scopes an application can hold. */
    public static final Set<String> SCOPES = Set.of("payments:write", "payments:read", "refunds:write", "refunds:read");

    @Id
    private UUID id;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "key_id", nullable = false, unique = true)
    private String keyId;
    @Column(name = "secret_hash", nullable = false)
    private String secretHash;
    @Column(nullable = false)
    private String scopes;
    @Column(nullable = false)
    private String label;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "created_by", nullable = false)
    private String createdBy;
    @Column(name = "expires_at")
    private Instant expiresAt;
    @Column(name = "revoked_at")
    private Instant revokedAt;
    @Column(name = "revoked_by")
    private String revokedBy;
    @Column(name = "last_used_at")
    private Instant lastUsedAt;
    @Version
    private int version;

    protected ApiCredentialEntity() {
    }

    public ApiCredentialEntity(UUID id, UUID tenantId, String keyId, String secretHash, Set<String> scopes, String label,
                               Instant expiresAt, String createdBy, Instant now) {
        this.id = id;
        this.tenantId = tenantId;
        this.keyId = keyId;
        this.secretHash = secretHash;
        this.scopes = scopes.stream().sorted().collect(Collectors.joining(" "));
        this.label = label;
        this.status = Status.ACTIVE;
        this.expiresAt = expiresAt;
        this.createdBy = createdBy;
        this.createdAt = now;
    }

    public boolean isUsable(Instant now) {
        return status == Status.ACTIVE && (expiresAt == null || now.isBefore(expiresAt));
    }

    public void revoke(String by, Instant now) {
        this.status = Status.REVOKED;
        this.revokedBy = by;
        this.revokedAt = now;
    }

    /** Records use at most every 5 minutes, so authentication does not write on every request. */
    public boolean touch(Instant now) {
        if (lastUsedAt == null || Duration.between(lastUsedAt, now).toMinutes() >= 5) {
            lastUsedAt = now;
            return true;
        }
        return false;
    }

    public Set<String> scopeSet() {
        return Arrays.stream(scopes.split(" ")).collect(Collectors.toUnmodifiableSet());
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public String getKeyId() { return keyId; }
    public String getSecretHash() { return secretHash; }
    public String getLabel() { return label; }
    public Status getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public Instant getLastUsedAt() { return lastUsedAt; }
}
