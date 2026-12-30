package com.globalunderscore.gupay.merchant;

import com.globalunderscore.gupay.payment.PaymentEnums.*;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** "This merchant may do this flow with this method, country and currency through this provider account." */
@Entity
@Table(name = "merchant_capability")
public class MerchantCapabilityEntity {

    @Id
    private UUID id;
    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;
    @Column(name = "provider_account_id", nullable = false)
    private UUID providerAccountId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Flow flow;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Method method;
    @Column(name = "provider_method", nullable = false)
    private String providerMethod;
    @Column(nullable = false)
    private String country;
    @Column(nullable = false)
    private String currency;
    @Column(name = "min_amount_minor")
    private Long minAmountMinor;
    @Column(name = "max_amount_minor")
    private Long maxAmountMinor;
    @Column(nullable = false)
    private boolean enabled;
    @Column(name = "approval_reference", nullable = false)
    private String approvalReference;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private int version;

    protected MerchantCapabilityEntity() {
    }

    public MerchantCapabilityEntity(UUID id, UUID merchantId, UUID providerAccountId, Flow flow, Method method,
                                    String providerMethod, String country, String currency, Long minAmountMinor,
                                    Long maxAmountMinor, boolean enabled, String approvalReference, Instant now) {
        this.id = id;
        this.merchantId = merchantId;
        this.providerAccountId = providerAccountId;
        this.flow = flow;
        this.method = method;
        this.providerMethod = providerMethod;
        this.country = country;
        this.currency = currency;
        this.minAmountMinor = minAmountMinor;
        this.maxAmountMinor = maxAmountMinor;
        this.enabled = enabled;
        this.approvalReference = approvalReference;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(Long minAmountMinor, Long maxAmountMinor, boolean enabled, String approvalReference, Instant now) {
        this.minAmountMinor = minAmountMinor;
        this.maxAmountMinor = maxAmountMinor;
        this.enabled = enabled;
        this.approvalReference = approvalReference;
        this.updatedAt = now;
    }

    public boolean accepts(long amountMinor) {
        return (minAmountMinor == null || amountMinor >= minAmountMinor) && (maxAmountMinor == null || amountMinor <= maxAmountMinor);
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public Flow getFlow() { return flow; }
    public Method getMethod() { return method; }
    public String getProviderMethod() { return providerMethod; }
    public String getCountry() { return country; }
    public String getCurrency() { return currency; }
    public Long getMinAmountMinor() { return minAmountMinor; }
    public Long getMaxAmountMinor() { return maxAmountMinor; }
    public boolean isEnabled() { return enabled; }
    public String getApprovalReference() { return approvalReference; }
    public int getVersion() { return version; }
}
