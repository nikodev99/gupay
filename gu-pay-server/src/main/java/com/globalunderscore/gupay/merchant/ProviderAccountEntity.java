package com.globalunderscore.gupay.merchant;

import com.globalunderscore.gupay.payment.PaymentEnums.Provider;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** A provider contract of a merchant. {@code credentialRef} names a server-side secret; the secret is never stored. */
@Entity
@Table(name = "provider_account")
public class ProviderAccountEntity {

    public enum Environment { SANDBOX, PRODUCTION }

    public enum Status { ACTIVE, DISABLED }

    @Id
    private UUID id;
    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Provider provider;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Environment environment;
    @Column(nullable = false)
    private String label;
    @Column(name = "credential_ref", nullable = false)
    private String credentialRef;
    @Column(name = "provider_merchant_ref")
    private String providerMerchantRef;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "settlement_delay_days", nullable = false)
    private int settlementDelayDays;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private int version;

    protected ProviderAccountEntity() {
    }

    public ProviderAccountEntity(UUID id, UUID merchantId, Provider provider, Environment environment, String label,
                                 String credentialRef, String providerMerchantRef, int settlementDelayDays, Instant now) {
        this.id = id;
        this.merchantId = merchantId;
        this.provider = provider;
        this.environment = environment;
        this.label = label;
        this.credentialRef = credentialRef;
        this.providerMerchantRef = providerMerchantRef;
        this.status = Status.ACTIVE;
        this.settlementDelayDays = settlementDelayDays;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String label, String credentialRef, String providerMerchantRef, Status status, int settlementDelayDays,
                       Instant now) {
        this.label = label;
        this.credentialRef = credentialRef;
        this.providerMerchantRef = providerMerchantRef;
        this.status = status;
        this.settlementDelayDays = settlementDelayDays;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public Provider getProvider() { return provider; }
    public Environment getEnvironment() { return environment; }
    public String getLabel() { return label; }
    public String getCredentialRef() { return credentialRef; }
    public String getProviderMerchantRef() { return providerMerchantRef; }
    public Status getStatus() { return status; }
    public int getSettlementDelayDays() { return settlementDelayDays; }
    public Instant getCreatedAt() { return createdAt; }
    public int getVersion() { return version; }
}
