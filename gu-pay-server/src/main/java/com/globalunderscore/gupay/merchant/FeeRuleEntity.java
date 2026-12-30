package com.globalunderscore.gupay.merchant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Expected fee from the provider agreement (immutable: a new rule with new dates replaces an old one). */
@Entity
@Immutable
@Table(name = "fee_rule")
public class FeeRuleEntity {

    @Id
    private UUID id;
    @Column(name = "provider_account_id", nullable = false)
    private UUID providerAccountId;
    @Column(nullable = false)
    private String operation;
    @Column(name = "provider_method")
    private String providerMethod;
    @Column(nullable = false)
    private String currency;
    @Column(name = "percent_bps", nullable = false)
    private int percentBps;
    @Column(name = "fixed_minor", nullable = false)
    private long fixedMinor;
    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;
    @Column(name = "valid_to")
    private LocalDate validTo;
    @Column(name = "source_reference", nullable = false)
    private String sourceReference;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "created_by", nullable = false)
    private String createdBy;

    protected FeeRuleEntity() {
    }

    public FeeRuleEntity(UUID id, UUID providerAccountId, String operation, String providerMethod, String currency, int percentBps,
                         long fixedMinor, LocalDate validFrom, LocalDate validTo, String sourceReference, Instant createdAt,
                         String createdBy) {
        this.id = id;
        this.providerAccountId = providerAccountId;
        this.operation = operation;
        this.providerMethod = providerMethod;
        this.currency = currency;
        this.percentBps = percentBps;
        this.fixedMinor = fixedMinor;
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.sourceReference = sourceReference;
        this.createdAt = createdAt;
        this.createdBy = createdBy;
    }

    public boolean appliesTo(String method, LocalDate day) {
        return (providerMethod == null || providerMethod.equals(method)) && !day.isBefore(validFrom)
                && (validTo == null || !day.isAfter(validTo));
    }

    public UUID getId() { return id; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public String getOperation() { return operation; }
    public String getProviderMethod() { return providerMethod; }
    public String getCurrency() { return currency; }
    public int getPercentBps() { return percentBps; }
    public long getFixedMinor() { return fixedMinor; }
    public LocalDate getValidFrom() { return validFrom; }
    public LocalDate getValidTo() { return validTo; }
    public String getSourceReference() { return sourceReference; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
}
