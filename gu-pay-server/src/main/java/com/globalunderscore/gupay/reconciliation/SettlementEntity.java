package com.globalunderscore.gupay.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One wallet of a PawaPay settlement (GET /v2/settlements), with its ledger posting once completed. */
@Entity
@Table(name = "settlement")
public class SettlementEntity {

    @Id
    private UUID id;
    @Column(name = "provider_account_id", nullable = false)
    private UUID providerAccountId;
    @Column(name = "provider_settlement_id", nullable = false)
    private String providerSettlementId;
    @Column(nullable = false)
    private String status;
    @Column(name = "settlement_date", nullable = false)
    private LocalDate settlementDate;
    @Column(name = "wallet_country", nullable = false)
    private String walletCountry;
    @Column(name = "wallet_currency", nullable = false)
    private String walletCurrency;
    @Column(name = "wallet_provider", nullable = false)
    private String walletProvider;
    @Column(name = "wallet_amount_minor", nullable = false)
    private long walletAmountMinor;
    @Column(name = "account_currency", nullable = false)
    private String accountCurrency;
    @Column(name = "settled_amount_minor")
    private Long settledAmountMinor;
    @Column(name = "bank_fee_minor")
    private Long bankFeeMinor;
    @Column(name = "destination_masked")
    private String destinationMasked;
    @Column(name = "posted_entry_id")
    private UUID postedEntryId;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private int version;

    protected SettlementEntity() {
    }

    public SettlementEntity(UUID id, UUID providerAccountId, String providerSettlementId, String walletCountry,
                            String walletCurrency, String walletProvider, Instant now) {
        this.id = id;
        this.providerAccountId = providerAccountId;
        this.providerSettlementId = providerSettlementId;
        this.walletCountry = walletCountry;
        this.walletCurrency = walletCurrency;
        this.walletProvider = walletProvider == null ? "" : walletProvider;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void refresh(String status, LocalDate date, long walletAmountMinor, String accountCurrency, Long settledAmountMinor,
                        Long bankFeeMinor, String destinationMasked, Instant now) {
        if (postedEntryId != null) {
            // posted settlements keep their posted figures; a later change is reported, not applied
            this.status = status;
            this.updatedAt = now;
            return;
        }
        this.status = status;
        this.settlementDate = date;
        this.walletAmountMinor = walletAmountMinor;
        this.accountCurrency = accountCurrency;
        this.settledAmountMinor = settledAmountMinor;
        this.bankFeeMinor = bankFeeMinor;
        this.destinationMasked = destinationMasked;
        this.updatedAt = now;
    }

    public void posted(UUID entryId) {
        this.postedEntryId = entryId;
    }

    public UUID getId() { return id; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public String getProviderSettlementId() { return providerSettlementId; }
    public String getStatus() { return status; }
    public LocalDate getSettlementDate() { return settlementDate; }
    public String getWalletCountry() { return walletCountry; }
    public String getWalletCurrency() { return walletCurrency; }
    public String getWalletProvider() { return walletProvider; }
    public long getWalletAmountMinor() { return walletAmountMinor; }
    public String getAccountCurrency() { return accountCurrency; }
    public Long getSettledAmountMinor() { return settledAmountMinor; }
    public Long getBankFeeMinor() { return bankFeeMinor; }
    public String getDestinationMasked() { return destinationMasked; }
    public UUID getPostedEntryId() { return postedEntryId; }
}
