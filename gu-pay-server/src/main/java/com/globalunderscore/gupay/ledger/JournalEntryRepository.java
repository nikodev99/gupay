package com.globalunderscore.gupay.ledger;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JournalEntryRepository extends JpaRepository<JournalEntryEntity, UUID> {

    Optional<JournalEntryEntity> findByEntryTypeAndSourceId(String entryType, UUID sourceId);

    List<JournalEntryEntity> findBySourceIdOrderByPostedAt(UUID sourceId);

    Page<JournalEntryEntity> findByPostedAtBetweenOrderByPostedAtDesc(Instant from, Instant to, Pageable page);
}
