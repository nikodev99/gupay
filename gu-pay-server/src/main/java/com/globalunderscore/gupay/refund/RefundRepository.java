package com.globalunderscore.gupay.refund;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefundRepository extends JpaRepository<RefundEntity, UUID>, JpaSpecificationExecutor<RefundEntity> {

    List<RefundEntity> findByIntentIdOrderByCreatedAt(UUID intentId);

    @Query("select r.intentId from RefundEntity r where r.id = :id")
    Optional<UUID> findIntentId(@Param("id") UUID refundId);

    Optional<RefundEntity> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

    Optional<RefundEntity> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<RefundEntity> findByProviderRequestId(UUID providerRequestId);

    List<RefundEntity> findByProviderTransactionId(String providerTransactionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RefundEntity r where r.id = :id")
    Optional<RefundEntity> lockById(@Param("id") UUID id);

    /** APPROVED refunds whose submission job was lost (instance stopped right after the approval committed). */
    @Query("select r.id from RefundEntity r where r.status = :status and r.updatedAt < :before order by r.updatedAt")
    List<UUID> findIdsByStatusUpdatedBefore(@Param("status") RefundStatus status, @Param("before") Instant before, Pageable page);

    @Query("select r.id from RefundEntity r where r.status in :statuses and r.nextCheckAt <= :now order by r.nextCheckAt")
    List<UUID> findIdsDueForCheck(@Param("statuses") Collection<RefundStatus> statuses, @Param("now") Instant now, Pageable page);

    @Query("""
            select r from RefundEntity r join PaymentAttemptEntity a on a.id = r.attemptId
             where a.providerAccountId = :account
               and ((r.createdAt >= :from and r.createdAt < :to) or (r.finalisedAt >= :from and r.finalisedAt < :to))""")
    List<RefundEntity> findForReconciliation(@Param("account") UUID providerAccountId, @Param("from") Instant from,
                                             @Param("to") Instant to);
}
