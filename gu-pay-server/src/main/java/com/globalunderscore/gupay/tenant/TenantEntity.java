package com.globalunderscore.gupay.tenant;

import com.globalunderscore.gupay.payment.PaymentEnums.Purpose;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** An application calling GU Pay (FMS, EduSysPro, GU website...). */
@Entity
@Table(name = "tenant")
public class TenantEntity {

    public enum Kind { GU_PRODUCT, GU_WEBSITE, CLIENT_APP }

    public enum Status { ACTIVE, SUSPENDED }

    /** "This application may collect for this merchant, for this purpose." */
    @Embeddable
    public static class MerchantPurpose {
        @Column(name = "merchant_id", nullable = false)
        private UUID merchantId;
        @Enumerated(EnumType.STRING)
        @Column(nullable = false)
        private Purpose purpose;

        protected MerchantPurpose() {
        }

        public MerchantPurpose(UUID merchantId, Purpose purpose) {
            this.merchantId = merchantId;
            this.purpose = purpose;
        }

        public UUID getMerchantId() { return merchantId; }
        public Purpose getPurpose() { return purpose; }

        @Override
        public boolean equals(Object o) {
            return o instanceof MerchantPurpose p && Objects.equals(merchantId, p.merchantId) && purpose == p.purpose;
        }

        @Override
        public int hashCode() {
            return Objects.hash(merchantId, purpose);
        }
    }

    @Id
    private UUID id;
    @Column(nullable = false, unique = true)
    private String code;
    @Column(nullable = false)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Kind kind;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tenant_return_origin", joinColumns = @JoinColumn(name = "tenant_id"))
    @Column(name = "origin", nullable = false)
    private Set<String> returnOrigins = new HashSet<>();
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tenant_merchant_purpose", joinColumns = @JoinColumn(name = "tenant_id"))
    private Set<MerchantPurpose> merchantPurposes = new HashSet<>();
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private int version;

    protected TenantEntity() {
    }

    public TenantEntity(UUID id, String code, String name, Kind kind, Instant now) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.kind = kind;
        this.status = Status.ACTIVE;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String name, Status status, Set<String> returnOrigins, Set<MerchantPurpose> merchantPurposes, Instant now) {
        this.name = name;
        this.status = status;
        this.returnOrigins.clear();
        this.returnOrigins.addAll(returnOrigins);
        this.merchantPurposes.clear();
        this.merchantPurposes.addAll(merchantPurposes);
        this.updatedAt = now;
    }

    public boolean allows(UUID merchantId, Purpose purpose) {
        return merchantPurposes.contains(new MerchantPurpose(merchantId, purpose));
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public Kind getKind() { return kind; }
    public Status getStatus() { return status; }
    public Set<String> getReturnOrigins() { return Set.copyOf(returnOrigins); }
    public Set<MerchantPurpose> getMerchantPurposes() { return Set.copyOf(merchantPurposes); }
    public Instant getCreatedAt() { return createdAt; }
    public int getVersion() { return version; }
}

