package com.globalunderscore.gupay.payment;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentAttemptRepository extends JpaRepository<PaymentAttemptEntity, UUID> {

    List<PaymentAttemptEntity> findByIntentIdOrderByAttemptNo(UUID intentId);

    /** Scalar lookup: does not put a stale attempt in the persistence context before the intent is locked. */
    @Query("select a.intentId from PaymentAttemptEntity a where a.id = :id")
    Optional<UUID> findIntentId(@Param("id") UUID attemptId);

    Optional<PaymentAttemptEntity> findByProviderRequestId(UUID providerRequestId);

    Optional<PaymentAttemptEntity> findFirstByIntentIdAndStatusNotIn(UUID intentId, Collection<AttemptStatus> finalStatuses);

    Optional<PaymentAttemptEntity> findFirstByIntentIdAndStatus(UUID intentId, AttemptStatus status);

    List<PaymentAttemptEntity> findByProviderTransactionId(String providerTransactionId);

    List<PaymentAttemptEntity> findByPhoneHash(String phoneHash);

    @Query("""
            select a.id from PaymentAttemptEntity a
             where a.status not in :finalStatuses and a.nextCheckAt <= :now
             order by a.nextCheckAt""")
    List<UUID> findIdsDueForCheck(@Param("finalStatuses") Collection<AttemptStatus> finalStatuses, @Param("now") Instant now,
                                  Pageable page);

    @Query("""
            select a from PaymentAttemptEntity a
             where a.providerAccountId = :account
               and ((a.createdAt >= :from and a.createdAt < :to) or (a.finalisedAt >= :from and a.finalisedAt < :to))
             order by a.createdAt""")
    List<PaymentAttemptEntity> findForReconciliation(@Param("account") UUID providerAccountId, @Param("from") Instant from,
                                                     @Param("to") Instant to);

    @Query("select a from PaymentAttemptEntity a where a.status not in :finalStatuses and a.createdAt < :before")
    List<PaymentAttemptEntity> findOpenCreatedBefore(@Param("finalStatuses") Collection<AttemptStatus> finalStatuses,
                                                     @Param("before") Instant before);
}
