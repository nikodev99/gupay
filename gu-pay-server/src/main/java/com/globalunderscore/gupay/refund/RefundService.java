package com.globalunderscore.gupay.refund;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.globalunderscore.gupay.audit.AdminAudit;
import com.globalunderscore.gupay.ledger.LedgerService;
import com.globalunderscore.gupay.ledger.Postings;
import com.globalunderscore.gupay.merchant.CapabilityService;
import com.globalunderscore.gupay.merchant.MerchantEntity;
import com.globalunderscore.gupay.merchant.MerchantRepository;
import com.globalunderscore.gupay.payment.*;
import com.globalunderscore.gupay.payment.api.PaymentApi;
import com.globalunderscore.gupay.platform.AfterCommit;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.platform.crypto.Digests;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.security.AdminActor;
import com.globalunderscore.gupay.security.ApiClient;
import com.globalunderscore.gupay.webhook.Events;
import org.jobrunr.scheduling.JobScheduler;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Refund requests, approvals and manual completion. A refund never exceeds what remains refundable (computed under the
 * intent's row lock); with merchant policy "approval required" it waits for a second person (requester ≠ approver).
 */
@Service
public class RefundService {

    private final RefundRepository refunds;
    private final PaymentIntentRepository intents;
    private final PaymentAttemptRepository attempts;
    private final MerchantRepository merchants;
    private final CapabilityService capabilities;
    private final PaymentHistory history;
    private final PaymentEvents events;
    private final LedgerService ledger;
    private final AdminAudit audit;
    private final JobScheduler jobs;
    private final TransactionTemplate tx;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public RefundService(RefundRepository refunds, PaymentIntentRepository intents, PaymentAttemptRepository attempts,
                         MerchantRepository merchants, CapabilityService capabilities, PaymentHistory history, PaymentEvents events,
                         LedgerService ledger, AdminAudit audit, JobScheduler jobs, TransactionTemplate tx, Clock clock) {
        this.refunds = refunds;
        this.intents = intents;
        this.attempts = attempts;
        this.merchants = merchants;
        this.capabilities = capabilities;
        this.history = history;
        this.events = events;
        this.ledger = ledger;
        this.audit = audit;
        this.jobs = jobs;
        this.tx = tx;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------------------ requests

    public PaymentApi.RefundView requestFromApplication(ApiClient client, PaymentApi.CreateRefund req, String idempotencyKey) {
        IntentRules.validateIdempotencyKey(idempotencyKey);
        String hash = Digests.sha256Hex(req.paymentId() + "\u001f" + req.amountMinor() + "\u001f" + req.reason());
        var existing = tx.execute(s -> refunds.findByTenantIdAndIdempotencyKey(client.tenantId(), idempotencyKey).orElse(null));
        if (existing != null) {
            if (!hash.equals(existing.getRequestHash())) {
                throw ApiException.unprocessable("idempotency_key_reused", "This Idempotency-Key was already used with a different request");
            }
            return get(existing.getId(), client.tenantId());
        }
        if (req.paymentId() == null) {
            throw ApiException.unprocessable("payment_required", "paymentId is required");
        }
        try {
            UUID id = tx.execute(s -> {
                PaymentIntentEntity intent = intents.findByIdAndTenantId(req.paymentId(), client.tenantId())
                        .orElseThrow(() -> ApiException.notFound("Payment"));
                return create(intent.getId(), req.amountMinor(), req.reason(), client.ref(), RefundEntity.Channel.API, idempotencyKey, hash,
                        client.tenantId()).getId();
            });
            return get(id, client.tenantId());
        } catch (DataIntegrityViolationException e) {
            var raced = tx.execute(s -> refunds.findByTenantIdAndIdempotencyKey(client.tenantId(), idempotencyKey).orElse(null));
            if (raced != null) {
                return get(raced.getId(), client.tenantId());
            }
            throw e;
        }
    }

    public UUID requestFromAdmin(AdminActor actor, UUID paymentId, Long amountMinor, String reason) {
        return tx.execute(s -> {
            RefundEntity refund = create(paymentId, amountMinor, reason, actor.ref(), RefundEntity.Channel.ADMIN, null, null, null);
            audit.record(actor, "REFUND_REQUEST", "REFUND", refund.getId(), reason,
                    Map.of("paymentId", paymentId, "amountMinor", refund.getAmountMinor(), "status", refund.getStatus().name()));
            return refund.getId();
        });
    }

    private RefundEntity create(UUID intentId, Long requestedMinor, String reason, String requestedBy, RefundEntity.Channel channel,
                                String idempotencyKey, String hash, UUID expectedTenant) {
        if (reason == null || reason.isBlank() || reason.length() > 300) {
            throw ApiException.unprocessable("reason_required", "A reason of at most 300 characters is required");
        }
        PaymentIntentEntity intent = intents.lockById(intentId).orElseThrow(() -> ApiException.notFound("Payment"));
        if (expectedTenant != null && !intent.getTenantId().equals(expectedTenant)) {
            throw ApiException.notFound("Payment");
        }
        if (!intent.getStatus().isCollected()) {
            throw ApiException.conflict("payment_not_refundable", "Only a collected payment can be refunded");
        }
        PaymentAttemptEntity attempt = attempts.findFirstByIntentIdAndStatus(intent.getId(), AttemptStatus.SUCCEEDED)
                .orElseThrow(() -> ApiException.conflict("payment_not_refundable", "No successful attempt"));
        if (capabilities.refundRoute(intent.getMerchantId(), attempt.getProviderAccountId()).isEmpty()) {
            throw ApiException.unprocessable("refund_not_enabled", "Refunds are not enabled for this merchant and provider");
        }
        List<RefundEntity> existing = refunds.findByIntentIdOrderByCreatedAt(intent.getId());
        long refundable = RefundRules.refundable(intent.getCapturedMinor(), snapshots(existing));
        long amount = requestedMinor == null ? refundable : requestedMinor;
        if (amount <= 0 || amount > refundable) {
            throw new ApiException(422, "amount_exceeds_refundable", "The amount exceeds what can still be refunded", List.of(),
                    Map.of("refundableMinor", refundable));
        }
        MerchantEntity merchant = merchants.findById(intent.getMerchantId()).orElseThrow();
        RefundStatus initial = merchant.isRefundApprovalRequired() ? RefundStatus.PENDING_APPROVAL : RefundStatus.APPROVED;
        Instant now = clock.instant();
        RefundEntity refund = refunds.saveAndFlush(new RefundEntity(Ids.next(now), intent.getId(), attempt.getId(),
                intent.getTenantId(), intent.getMerchantId(), amount, intent.getCurrency(), reason.strip(), initial,
                UUID.randomUUID(), requestedBy, channel, idempotencyKey, hash, now));
        refreshIntent(intent, requestedBy, "refund " + refund.getId() + " requested");
        if (initial == RefundStatus.APPROVED) {
            submitAfterCommit(refund.getId());
        }
        return refund;
    }

    // ------------------------------------------------------------------------------------------ decisions

    public void approve(AdminActor actor, UUID refundId) {
        tx.executeWithoutResult(s -> {
            PaymentIntentEntity intent = lockIntentOf(refundId);
            RefundEntity refund = refunds.findById(refundId).orElseThrow();
            if (refund.getStatus() != RefundStatus.PENDING_APPROVAL) {
                throw ApiException.conflict("invalid_state", "This refund is not waiting for approval");
            }
            if (refund.getRequestedBy().equals(actor.ref())) {
                throw ApiException.conflict("four_eyes_required", "Another person must approve a refund you requested");
            }
            refund.approve(actor.ref(), clock.instant());
            refreshIntent(intent, actor.ref(), "refund " + refundId + " approved");
            audit.record(actor, "REFUND_APPROVE", "REFUND", refundId, null, Map.of("amountMinor", refund.getAmountMinor()));
            submitAfterCommit(refundId);
        });
    }

    public void reject(AdminActor actor, UUID refundId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw ApiException.unprocessable("reason_required", "A reason is required");
        }
        tx.executeWithoutResult(s -> {
            PaymentIntentEntity intent = lockIntentOf(refundId);
            RefundEntity refund = refunds.findById(refundId).orElseThrow();
            if (refund.getStatus() != RefundStatus.PENDING_APPROVAL) {
                throw ApiException.conflict("invalid_state", "This refund is not waiting for approval");
            }
            refund.reject(actor.ref(), reason, clock.instant());
            refreshIntent(intent, actor.ref(), "refund " + refundId + " rejected");
            events.refund(refund, intent, Events.REFUND_FAILED);
            audit.record(actor, "REFUND_REJECT", "REFUND", refundId, reason, Map.of());
        });
    }

    /** Finance paid the customer back outside the provider (provider cannot refund): evidence required. */
    public void completeManually(AdminActor actor, UUID refundId, String externalReference, String evidence) {
        if (externalReference == null || externalReference.isBlank() || evidence == null || evidence.isBlank()) {
            throw ApiException.unprocessable("evidence_required", "The external reference and the evidence are required");
        }
        tx.executeWithoutResult(s -> {
            PaymentIntentEntity intent = lockIntentOf(refundId);
            RefundEntity refund = refunds.findById(refundId).orElseThrow();
            if (refund.getStatus() != RefundStatus.MANUAL_REQUIRED) {
                throw ApiException.conflict("invalid_state", "This refund does not need a manual completion");
            }
            refund.completeManually(externalReference.strip(), evidence.strip(), clock.instant());
            PaymentAttemptEntity attempt = attempts.findById(refund.getAttemptId()).orElseThrow();
            ledger.post(Postings.manualRefund(refundId, refund.getMerchantId(), attempt.getProviderAccountId(), refund.getCurrency(),
                    refund.getAmountMinor(), intent.getExternalReference()), actor.ref());
            refreshIntent(intent, actor.ref(), "refund " + refundId + " completed manually");
            events.refund(refund, intent, Events.REFUND_SUCCEEDED);
            audit.record(actor, "REFUND_MANUAL_COMPLETE", "REFUND", refundId, null,
                    Map.of("externalReference", externalReference, "evidence", evidence));
        });
    }

    // ------------------------------------------------------------------------------------------ shared

    public PaymentApi.RefundView get(UUID refundId, UUID tenantId) {
        return tx.execute(s -> {
            RefundEntity r = (tenantId == null ? refunds.findById(refundId) : refunds.findByIdAndTenantId(refundId, tenantId))
                    .orElseThrow(() -> ApiException.notFound("Refund"));
            PaymentIntentEntity intent = intents.findById(r.getIntentId()).orElseThrow();
            return new PaymentApi.RefundView(r.getId(), r.getIntentId(), intent.getExternalReference(), r.getStatus().name(),
                    r.getAmountMinor(), r.getCurrency(), r.getReason(), r.getFailureCode(), r.getCreatedAt(), r.getFinalisedAt());
        });
    }

    /** Recomputes refunded amount and status of a collected intent from its refunds. Caller holds the intent lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refreshIntent(PaymentIntentEntity intent, String actor, String reason) {
        List<RefundRules.RefundSnapshot> snapshots = snapshots(refunds.findByIntentIdOrderByCreatedAt(intent.getId()));
        Instant now = clock.instant();
        intent.setRefunded(RefundRules.refundedSucceeded(snapshots), now);
        PaymentStatus target = RefundRules.intentStatus(intent.getCapturedMinor(), snapshots);
        if (target != intent.getStatus()) {
            PaymentStatus previous = intent.moveTo(target, now);
            history.intent(intent.getId(), previous, target, reason, actor);
        }
    }

    PaymentIntentEntity lockIntentOf(UUID refundId) {
        UUID intentId = refunds.findIntentId(refundId).orElseThrow(() -> ApiException.notFound("Refund"));
        return intents.lockById(intentId).orElseThrow();
    }

    private void submitAfterCommit(UUID refundId) {
        AfterCommit.run(() -> jobs.<RefundOrchestrator>enqueue(refundId, o -> o.submit(refundId)));
    }

    private static List<RefundRules.RefundSnapshot> snapshots(List<RefundEntity> list) {
        return list.stream().map(r -> new RefundRules.RefundSnapshot(r.getAmountMinor(), r.getStatus())).toList();
    }
}
