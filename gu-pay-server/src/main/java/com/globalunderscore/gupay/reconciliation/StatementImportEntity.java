package com.globalunderscore.gupay.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "statement_import")
public class StatementImportEntity {

    @Id
    private UUID id;
    @Column(name = "provider_account_id", nullable = false)
    private UUID providerAccountId;
    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;
    @Column(name = "period_end", nullable = false)
    private LocalDate periodEnd;
    @Column(name = "source_name", nullable = false)
    private String sourceName;
    @Column(name = "content_sha256", nullable = false)
    private String contentSha256;
    @Column(name = "line_count", nullable = false)
    private int lineCount;
    @Column(name = "matched_count", nullable = false)
    private int matchedCount;
    @Column(name = "exception_count", nullable = false)
    private int exceptionCount;
    @Column(name = "imported_by", nullable = false)
    private String importedBy;
    @Column(name = "imported_at", nullable = false)
    private Instant importedAt;

    protected StatementImportEntity() {
    }

    public StatementImportEntity(UUID id, UUID providerAccountId, LocalDate periodStart, LocalDate periodEnd, String sourceName,
                                 String contentSha256, int lineCount, int matchedCount, int exceptionCount, String importedBy,
                                 Instant importedAt) {
        this.id = id;
        this.providerAccountId = providerAccountId;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.sourceName = sourceName;
        this.contentSha256 = contentSha256;
        this.lineCount = lineCount;
        this.matchedCount = matchedCount;
        this.exceptionCount = exceptionCount;
        this.importedBy = importedBy;
        this.importedAt = importedAt;
    }

    public UUID getId() { return id; }
    public UUID getProviderAccountId() { return providerAccountId; }
    public LocalDate getPeriodStart() { return periodStart; }
    public LocalDate getPeriodEnd() { return periodEnd; }
    public String getSourceName() { return sourceName; }
    public int getLineCount() { return lineCount; }
    public int getMatchedCount() { return matchedCount; }
    public int getExceptionCount() { return exceptionCount; }
    public String getImportedBy() { return importedBy; }
    public Instant getImportedAt() { return importedAt; }
}
