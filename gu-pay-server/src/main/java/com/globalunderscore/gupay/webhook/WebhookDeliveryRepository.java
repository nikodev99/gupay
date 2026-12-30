package com.globalunderscore.gupay.webhook;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDeliveryEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from WebhookDeliveryEntity d where d.id = :id")
    Optional<WebhookDeliveryEntity> lockById(@Param("id") UUID id);

    @Query("""
            select d.id from WebhookDeliveryEntity d
             where d.status = com.globalunderscore.gupay.webhook.WebhookDeliveryEntity.Status.PENDING
               and d.nextAttemptAt <= :now and (d.leaseUntil is null or d.leaseUntil < :now)
             order by d.nextAttemptAt""")
    List<UUID> findDueIds(@Param("now") Instant now, Pageable page);

    List<WebhookDeliveryEntity> findByEventIdIn(Collection<UUID> eventIds);

    Page<WebhookDeliveryEntity> findByStatusOrderByCreatedAtDesc(WebhookDeliveryEntity.Status status, Pageable page);

    Page<WebhookDeliveryEntity> findAllByOrderByCreatedAtDesc(Pageable page);

    long countByStatus(WebhookDeliveryEntity.Status status);
}
