package com.globalunderscore.gupay.ledger;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JournalLineRepository extends JpaRepository<JournalLineEntity, Long> {

    List<JournalLineEntity> findByEntryIdIn(Collection<UUID> entryIds);

    /** Debits minus credits of an account. */
    @Query("select coalesce(sum(l.debitMinor), 0) - coalesce(sum(l.creditMinor), 0) from JournalLineEntity l where l.accountId = :account")
    long debitMinusCredit(@Param("account") UUID accountId);

    /** Debits minus credits of an account over a posting period. */
    @Query("""
            select coalesce(sum(l.debitMinor), 0) - coalesce(sum(l.creditMinor), 0)
              from JournalLineEntity l join JournalEntryEntity e on e.id = l.entryId
             where l.accountId = :account and e.postedAt >= :from and e.postedAt < :to""")
    long debitMinusCreditBetween(@Param("account") UUID accountId, @Param("from") Instant from, @Param("to") Instant to);
}
