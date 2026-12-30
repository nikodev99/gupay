package com.globalunderscore.gupay.merchant;

import com.globalunderscore.gupay.payment.PaymentEnums.MerchantRelationship;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "merchant")
public class MerchantEntity {

    public enum Status { ONBOARDING, ACTIVE, SUSPENDED, CLOSED }

    public enum KybStatus { NOT_REQUIRED, PENDING, APPROVED, REJECTED }

    @Id
    private UUID id;
    @Column(nullable = false, unique = true)
    private String code;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MerchantRelationship relationship;
    @Column(name = "legal_name", nullable = false)
    private String legalName;
    @Column(name = "display_name", nullable = false)
    private String displayName;
    @Column(name = "statement_descriptor", nullable = false)
    private String statementDescriptor;
    @Column(nullable = false)
    private String country;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Enumerated(EnumType.STRING)
    @Column(name = "kyb_status", nullable = false)
    private KybStatus kybStatus;
    @Column(name = "kyb_reviewed_at")
    private Instant kybReviewedAt;
    @Column(name = "settlement_profile_ref")
    private String settlementProfileRef;
    @Column(name = "refund_approval_required", nullable = false)
    private boolean refundApprovalRequired;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private int version;

    protected MerchantEntity() {
    }

    public MerchantEntity(UUID id, String code, MerchantRelationship relationship, String legalName, String displayName,
                          String statementDescriptor, String country, Status status, KybStatus kybStatus,
                          boolean refundApprovalRequired, Instant now) {
        this.id = id;
        this.code = code;
        this.relationship = relationship;
        this.legalName = legalName;
        this.displayName = displayName;
        this.statementDescriptor = statementDescriptor;
        this.country = country;
        this.status = status;
        this.kybStatus = kybStatus;
        this.refundApprovalRequired = refundApprovalRequired;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String legalName, String displayName, String statementDescriptor, Status status, KybStatus kybStatus,
                       String settlementProfileRef, boolean refundApprovalRequired, Instant now) {
        if (kybStatus != this.kybStatus) {
            this.kybReviewedAt = now;
        }
        this.legalName = legalName;
        this.displayName = displayName;
        this.statementDescriptor = statementDescriptor;
        this.status = status;
        this.kybStatus = kybStatus;
        this.settlementProfileRef = settlementProfileRef;
        this.refundApprovalRequired = refundApprovalRequired;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public MerchantRelationship getRelationship() { return relationship; }
    public String getLegalName() { return legalName; }
    public String getDisplayName() { return displayName; }
    public String getStatementDescriptor() { return statementDescriptor; }
    public String getCountry() { return country; }
    public Status getStatus() { return status; }
    public KybStatus getKybStatus() { return kybStatus; }
    public Instant getKybReviewedAt() { return kybReviewedAt; }
    public String getSettlementProfileRef() { return settlementProfileRef; }
    public boolean isRefundApprovalRequired() { return refundApprovalRequired; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public int getVersion() { return version; }
}
