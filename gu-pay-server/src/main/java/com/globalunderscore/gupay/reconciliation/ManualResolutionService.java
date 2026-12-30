package com.globalunderscore.gupay.reconciliation;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.payment.AttemptStatus;
import com.globalunderscore.gupay.payment.PaymentAttemptEntity;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.provider.PaymentProvider;
import com.globalunderscore.gupay.provider.ProviderObservation;
import com.globalunderscore.gupay.reconciliation.ManualResolutionEntity.*;
import com.globalunderscore.gupay.audit.AdminAudit;
import com.globalunderscore.gupay.merchant.ProviderAccountRepository;
import com.globalunderscore.gupay.payment.PaymentAttemptRepository;
import com.globalunderscore.gupay.payment.PaymentOrchestrator;
import com.globalunderscore.gupay.provider.ProviderRegistry;
import com.globalunderscore.gupay.security.AdminActor;
import com.globalunderscore.gupay.security.Roles;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Last resort for an attempt the provider cannot settle (UNKNOWN, NEEDS_ATTENTION...). Requested with a reason and
 * evidence, approved by another SUPER_ADMIN. At approval the provider is asked once more: if it now gives a final
 * answer, that answer is applied and the request is SUPERSEDED.
 */
@Service
public class ManualResolutionService {

    private final ManualResolutionRepository resolutions;
    private final PaymentAttemptRepository attempts;
    private final ProviderAccountRepository accounts;
    private final ProviderRegistry registry;
    private final PaymentOrchestrator orchestrator;
    private final AdminAudit audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ManualResolutionService(ManualResolutionRepository resolutions, PaymentAttemptRepository attempts,
                                   ProviderAccountRepository accounts, ProviderRegistry registry, PaymentOrchestrator orchestrator,
                                   AdminAudit audit, TransactionTemplate tx, Clock clock) {
        this.resolutions = resolutions;
        this.attempts = attempts;
        this.accounts = accounts;
        this.registry = registry;
        this.orchestrator = orchestrator;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
    }

    public UUID request(AdminActor actor, UUID attemptId, ManualResolutionEntity.Target target, String providerTransactionId, String reason, String evidence) {
        if (reason == null || reason.isBlank() || evidence == null || evidence.isBlank()) {
            throw ApiException.unprocessable("evidence_required", "A reason and a reference to the evidence are required");
        }
        if (target == Target.SUCCEEDED && (providerTransactionId == null || providerTransactionId.isBlank())) {
            throw ApiException.unprocessable("provider_reference_required", "A success needs the provider transaction reference");
        }
        try {
            return tx.execute(s -> {
                PaymentAttemptEntity attempt = attempts.findById(attemptId).orElseThrow(() -> ApiException.notFound("Attempt"));
                if (attempt.getStatus().isFinal() || attempt.getStatus() == AttemptStatus.CREATED) {
                    throw ApiException.conflict("invalid_state", "Only a pending attempt can be resolved manually");
                }
                ManualResolutionEntity r = resolutions.saveAndFlush(new ManualResolutionEntity(Ids.next(), attemptId, target,
                        providerTransactionId, reason.strip(), evidence.strip(), actor.ref(), clock.instant()));
                audit.record(actor, "MANUAL_RESOLUTION_REQUEST", "PAYMENT_ATTEMPT", attemptId, reason,
                        Map.of("target", target.name(), "evidence", evidence));
                return r.getId();
            });
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("resolution_pending", "A manual resolution is already waiting for this attempt");
        }
    }

    public Status approve(AdminActor actor, UUID resolutionId, String note) {
        if (!actor.has(Roles.SUPER_ADMIN)) {
            throw ApiException.forbidden("access_denied", "Only a super administrator approves a manual resolution");
        }
        ManualResolutionEntity pending = tx.execute(s -> resolutions.findById(resolutionId).orElseThrow(() -> ApiException.notFound("Resolution")));
        if (pending.getStatus() != Status.PENDING) {
            throw ApiException.conflict("invalid_state", "This resolution was already decided");
        }
        if (pending.getRequestedBy().equals(actor.ref())) {
            throw ApiException.conflict("four_eyes_required", "Another person must approve a resolution you requested");
        }
        // the provider's own answer always wins over a manual decision
        PaymentAttemptEntity attempt = tx.execute(s -> attempts.findById(pending.getAttemptId()).orElseThrow());
        ProviderAccountEntity account = tx.execute(s -> accounts.findById(attempt.getProviderAccountId()).orElseThrow());
        try {
            ProviderObservation seen = registry.get(account.getProvider()).collectionStatus(account, attempt.getProviderRequestId());
            if (seen.state().isFinal()) {
                orchestrator.apply(attempt.getId(), seen, "manual-resolution-check", null);
                decide(actor, resolutionId, Status.SUPERSEDED, "the provider gave a final status: " + seen.rawStatus());
                return Status.SUPERSEDED;
            }
        } catch (PaymentProvider.ProviderUnavailableException | ApiException e) {
            // provider unreachable: the manual decision applies
        }
        tx.executeWithoutResult(s -> {
            ManualResolutionEntity r = resolutions.findById(resolutionId).orElseThrow();
            r.decide(Status.APPLIED, actor.ref(), note, clock.instant());
            orchestrator.applyManual(r.getAttemptId(), r.getTargetStatus() == Target.SUCCEEDED ? AttemptStatus.SUCCEEDED
                    : AttemptStatus.FAILED, r.getProviderTransactionId(), actor.ref(), r.getReason());
            audit.record(actor, "MANUAL_RESOLUTION_APPLY", "PAYMENT_ATTEMPT", r.getAttemptId(), note,
                    Map.of("resolutionId", resolutionId, "target", r.getTargetStatus().name()));
        });
        return Status.APPLIED;
    }

    public void reject(AdminActor actor, UUID resolutionId, String note) {
        decide(actor, resolutionId, Status.REJECTED, note);
    }

    private void decide(AdminActor actor, UUID resolutionId, Status outcome, String note) {
        tx.executeWithoutResult(s -> {
            ManualResolutionEntity r = resolutions.findById(resolutionId).orElseThrow(() -> ApiException.notFound("Resolution"));
            r.decide(outcome, actor.ref(), note, clock.instant());
            audit.record(actor, "MANUAL_RESOLUTION_" + outcome, "PAYMENT_ATTEMPT", r.getAttemptId(), note,
                    Map.of("resolutionId", resolutionId));
        });
    }
}
