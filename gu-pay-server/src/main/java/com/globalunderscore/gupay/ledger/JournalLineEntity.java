package com.globalunderscore.gupay.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "journal_line")
public class JournalLineEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "entry_id", nullable = false)
    private UUID entryId;
    @Column(name = "account_id", nullable = false)
    private UUID accountId;
    @Column(name = "debit_minor", nullable = false)
    private long debitMinor;
    @Column(name = "credit_minor", nullable = false)
    private long creditMinor;

    protected JournalLineEntity() {
    }

    public JournalLineEntity(UUID entryId, UUID accountId, long debitMinor, long creditMinor) {
        this.entryId = entryId;
        this.accountId = accountId;
        this.debitMinor = debitMinor;
        this.creditMinor = creditMinor;
    }

    public Long getId() { return id; }
    public UUID getEntryId() { return entryId; }
    public UUID getAccountId() { return accountId; }
    public long getDebitMinor() { return debitMinor; }
    public long getCreditMinor() { return creditMinor; }
}
