package com.globalunderscore.gupay.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "journal_entry")
public class JournalEntryEntity {

    @Id
    private UUID id;
    @Column(name = "entry_type", nullable = false)
    private String entryType;
    @Column(name = "source_type", nullable = false)
    private String sourceType;
    @Column(name = "source_id", nullable = false)
    private UUID sourceId;
    @Column(nullable = false)
    private String currency;
    @Column(nullable = false)
    private String description;
    @Column(name = "posted_at", nullable = false)
    private Instant postedAt;
    @Column(name = "posted_by", nullable = false)
    private String postedBy;
    @Column(name = "reverses_entry_id")
    private UUID reversesEntryId;

    protected JournalEntryEntity() {
    }

    public JournalEntryEntity(UUID id, String entryType, String sourceType, UUID sourceId, String currency, String description,
                              Instant postedAt, String postedBy, UUID reversesEntryId) {
        this.id = id;
        this.entryType = entryType;
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.currency = currency;
        this.description = description.length() > 300 ? description.substring(0, 300) : description;
        this.postedAt = postedAt;
        this.postedBy = postedBy;
        this.reversesEntryId = reversesEntryId;
    }

    public UUID getId() { return id; }
    public String getEntryType() { return entryType; }
    public String getSourceType() { return sourceType; }
    public UUID getSourceId() { return sourceId; }
    public String getCurrency() { return currency; }
    public String getDescription() { return description; }
    public Instant getPostedAt() { return postedAt; }
    public String getPostedBy() { return postedBy; }
    public UUID getReversesEntryId() { return reversesEntryId; }
}
