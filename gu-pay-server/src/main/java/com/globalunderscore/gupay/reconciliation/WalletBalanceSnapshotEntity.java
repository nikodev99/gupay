package com.globalunderscore.gupay.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "wallet_balance_snapshot")
public class WalletBalanceSnapshotEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "provider_account_id", nullable = false)
    private UUID providerAccountId;
    @Column(nullable = false)
    private String country;
    @Column(nullable = false)
    private String currency;
    @Column(name = "wallet_provider", nullable = false)
    private String walletProvider;
    @Column(name = "provider_balance_minor", nullable = false)
    private long providerBalanceMinor;
    @Column(name = "ledger_balance_minor", nullable = false)
    private long ledgerBalanceMinor;
    @Column(name = "taken_at", nullable = false)
    private Instant takenAt;

    protected WalletBalanceSnapshotEntity() {
    }

    public WalletBalanceSnapshotEntity(UUID providerAccountId, String country, String currency, String walletProvider,
                                       long providerBalanceMinor, long ledgerBalanceMinor, Instant takenAt) {
        this.providerAccountId = providerAccountId;
        this.country = country == null ? "" : country;
        this.currency = currency;
        this.walletProvider = walletProvider == null ? "" : walletProvider;
        this.providerBalanceMinor = providerBalanceMinor;
        this.ledgerBalanceMinor = ledgerBalanceMinor;
        this.takenAt = takenAt;
    }

    public Long getId() { return id; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public String getCountry() { return country; }
    public String getCurrency() { return currency; }
    public String getWalletProvider() { return walletProvider; }
    public long getProviderBalanceMinor() { return providerBalanceMinor; }
    public long getLedgerBalanceMinor() { return ledgerBalanceMinor; }
    public Instant getTakenAt() { return takenAt; }
}
