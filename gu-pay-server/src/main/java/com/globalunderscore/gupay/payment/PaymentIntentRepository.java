package com.globalunderscore.gupay.payment;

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

public interface PaymentIntentRepository extends JpaRepository<PaymentIntentEntity, UUID>,
        JpaSpecificationExecutor<PaymentIntentEntity> {

    Optional<PaymentIntentEntity> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

    Optional<PaymentIntentEntity> findByCheckoutTokenHash(String checkoutTokenHash);

    Optional<PaymentIntentEntity> findByIdAndTenantId(UUID id, UUID tenantId);

    List<PaymentIntentEntity> findByTenantIdAndExternalReferenceOrderByCreatedAtDesc(UUID tenantId, String externalReference);

    /** Row lock: every change of an intent and of its attempts is serialised on it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentIntentEntity p where p.id = :id")
    Optional<PaymentIntentEntity> lockById(@Param("id") UUID id);

    @Query("""
            select p from PaymentIntentEntity p
             where p.tenantId = :tenantId and p.merchantId = :merchantId and p.externalReference = :reference
               and p.status not in :closed""")
    Optional<PaymentIntentEntity> findLive(@Param("tenantId") UUID tenantId, @Param("merchantId") UUID merchantId,
                                           @Param("reference") String reference,
                                           @Param("closed") Collection<PaymentStatus> closed);

    @Query("select p.id from PaymentIntentEntity p where p.status = :status and p.expiresAt <= :now order by p.expiresAt")
    List<UUID> findIdsByStatusExpiringBefore(@Param("status") PaymentStatus status, @Param("now") Instant now, Pageable page);
}
