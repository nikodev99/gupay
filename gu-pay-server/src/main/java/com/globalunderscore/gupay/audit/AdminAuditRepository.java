package com.globalunderscore.gupay.audit;

import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminAuditRepository extends JpaRepository<AdminAuditEntity, Long> {

    Page<AdminAuditEntity> findByOccurredAtBetweenOrderByIdDesc(Instant from, Instant to, Pageable page);

    Page<AdminAuditEntity> findByTargetTypeAndTargetIdOrderByIdDesc(String targetType, String targetId, Pageable page);
}
