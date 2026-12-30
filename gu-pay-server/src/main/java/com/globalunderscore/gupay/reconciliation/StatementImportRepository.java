package com.globalunderscore.gupay.reconciliation;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StatementImportRepository extends JpaRepository<StatementImportEntity, UUID> {

    boolean existsByProviderAccountIdAndContentSha256(UUID providerAccountId, String contentSha256);

    Page<StatementImportEntity> findAllByOrderByImportedAtDesc(Pageable page);
}
