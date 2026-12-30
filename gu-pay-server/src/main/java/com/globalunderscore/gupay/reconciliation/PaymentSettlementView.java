package com.globalunderscore.gupay.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Read-only mapping of the SQL view payment_settlement_view (FIFO coverage of collections by settlements). */
@Entity
@Immutable
@Table(name = "payment_settlement_view")
public class PaymentSettlementView {

    @Id
    @Column(name = "intent_id")
    private UUID intentId;
    @Column(name = "provider_account_id")
    private UUID providerAccountId;
    @Column
    private String currency;
    @Column(name = "net_minor")
    private long netMinor;
    @Column(name = "succeeded_at")
    private Instant succeededAt;
    @Column(name = "expected_settlement_date")
    private LocalDate expectedSettlementDate;
    @Column(name = "settlement_id")
    private UUID settlementId;
    @Column(name = "settlement_date")
    private LocalDate settlementDate;

    protected PaymentSettlementView() {
    }

    public boolean settled() {
        return settlementId != null;
    }

    public UUID getIntentId() { return intentId; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public String getCurrency() { return currency; }
    public long getNetMinor() { return netMinor; }
    public Instant getSucceededAt() { return succeededAt; }
    public LocalDate getExpectedSettlementDate() { return expectedSettlementDate; }
    public UUID getSettlementId() { return settlementId; }
    public LocalDate getSettlementDate() { return settlementDate; }
}
