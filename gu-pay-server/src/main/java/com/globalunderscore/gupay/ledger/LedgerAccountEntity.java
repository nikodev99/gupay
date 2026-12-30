package com.globalunderscore.gupay.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "ledger_account")
public class LedgerAccountEntity {

    public enum OwnerType { GU, MERCHANT }

    @Id
    private UUID id;
    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;
    @Enumerated(EnumType.STRING)
    @Column(name = "owner_type", nullable = false)
    private OwnerType ownerType;
    @Column(name = "provider_account_id")
    private UUID providerAccountId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Posting.AccountType type;
    @Column(nullable = false)
    private String currency;
    @Column(name = "normal_side", nullable = false)
    private String normalSide;
    @Column(nullable = false)
    private String name;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected LedgerAccountEntity() {
    }

    public LedgerAccountEntity(UUID id, UUID merchantId, OwnerType ownerType, UUID providerAccountId, Posting.AccountType type,
                               String currency, String name, Instant now) {
        this.id = id;
        this.merchantId = merchantId;
        this.ownerType = ownerType;
        this.providerAccountId = providerAccountId;
        this.type = type;
        this.currency = currency;
        this.normalSide = String.valueOf(type.normalSide());
        this.name = name;
        this.createdAt = now;
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public OwnerType getOwnerType() { return ownerType; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public Posting.AccountType getType() { return type; }
    public String getCurrency() { return currency; }
    public String getNormalSide() { return normalSide; }
    public String getName() { return name; }
}
