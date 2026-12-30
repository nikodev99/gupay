package com.globalunderscore.gupay.refund;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.UUID;

import com.globalunderscore.gupay.ledger.LedgerService;
import com.globalunderscore.gupay.ledger.Postings;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.merchant.ProviderAccountRepository;
import com.globalunderscore.gupay.payment.*;
import com.globalunderscore.gupay.platform.Backoff;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.provider.PaymentProvider.*;
import com.globalunderscore.gupay.provider.ProviderObservation;
import com.globalunderscore.gupay.provider.ProviderRegistry;
import com.globalunderscore.gupay.reconciliation.ExceptionRecorder;
import com.globalunderscore.gupay.reconciliation.ExceptionRecorder.Refs;
import com.globalunderscore.gupay.reconciliation.ExceptionType;
import com.globalunderscore.gupay.webhook.Events;
import org.jobrunr.jobs.annotations.Job;
import org.jobrunr.jobs.annotations.Recurring;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Sends approved refunds to the provider and follows them to a final status (same rules as collections). */
@Service
public class RefundOrchestrator {

    private static final EnumSet<RefundStatus> AWAITING = EnumSet.of(RefundStatus.SUBMITTED, RefundStatus.PROCESSING,
            RefundStatus.IN_RECONCILIATION, RefundStatus.UNKNOWN);

    private record Ctx(RefundEntity refund, PaymentAttemptEntity attempt, ProviderAccountEntity account) {
    }

    private final RefundRepository refunds;
    private final RefundService refundService;
    private final PaymentIntentRepository intents;
    private final PaymentAttemptRepository attempts;
    private final ProviderAccountRepository accounts;
    private final ProviderRegistry registry;
    private final LedgerService ledger;
    private final PaymentEvents events;
    private final ExceptionRecorder exceptions;
    private final TransactionTemplate tx;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public RefundOrchestrator(RefundRepository refunds, RefundService refundService, PaymentIntentRepository intents,
                              PaymentAttemptRepository attempts, ProviderAccountRepository accounts, ProviderRegistry registry,
                              LedgerService ledger, PaymentEvents events, ExceptionRecorder exceptions, TransactionTemplate tx,
                              Clock clock) {
        this.refunds = refunds;
        this.refundService = refundService;
        this.intents = intents;
        this.attempts = attempts;
        this.accounts = accounts;
        this.registry = registry;
        this.ledger = ledger;
        this.events = events;
        this.exceptions = exceptions;
        this.tx = tx;
        this.clock = clock;
    }

    @Job(name = "Submit refund %0", retries = 2)
    public void submit(UUID refundId) {
        Ctx c = tx.execute(s -> load(refundId));
        if (c == null || c.refund().getStatus() != RefundStatus.APPROVED) {
            return;
        }
        Submission result;
        try {
            result = registry.get(c.account().getProvider()).initiateRefund(c.account(), new RefundRequest(
                    c.refund().getProviderRequestId(), c.attempt().getProviderRequestId(), c.refund().getAmountMinor(),
                    c.refund().getCurrency(), c.refund().getId().toString()));
        } catch (ProviderUnavailableException e) {
            result = Submission.unknown(e.getMessage());
        } catch (ApiException | IllegalArgumentException e) {
            result = new Submission(Submission.Kind.REJECTED, null, "NOT_SENT", e.getMessage());
        }
        Submission r = result;
        tx.executeWithoutResult(s -> {
            PaymentIntentEntity intent = refundService.lockIntentOf(refundId);
            RefundEntity refund = refunds.findById(refundId).orElseThrow();
            if (refund.getStatus() != RefundStatus.APPROVED) {
                return;
            }
            Instant now = clock.instant();
            refund.recordProvider(r.rawStatus(), null, r.failureCode(), r.failureMessage());
            switch (r.kind()) {
                case ACCEPTED, DUPLICATE -> {
                    refund.moveTo(RefundStatus.SUBMITTED, now);
                    refund.checked(now, now.plus(Backoff.nextStatusCheck(0, Duration.ZERO)));
                }
                case NOT_SUPPORTED -> refund.moveTo(RefundStatus.MANUAL_REQUIRED, now);
                case REJECTED -> {
                    refund.moveTo(RefundStatus.FAILED, now);
                    events.refund(refund, intent, Events.REFUND_FAILED);
                }
                case UNKNOWN -> {
                    refund.moveTo(RefundStatus.UNKNOWN, now);
                    refund.checked(now, now.plusSeconds(30));
                }
            }
            refundService.refreshIntent(intent, "provider", "refund " + refundId + " " + refund.getStatus());
        });
    }

    @Job(name = "Check refund %0", retries = 2)
    public void check(UUID refundId) {
        Ctx c = tx.execute(s -> load(refundId));
        if (c == null) {
            return;
        }
        ProviderObservation seen;
        try {
            seen = registry.get(c.account().getProvider()).refundStatus(c.account(), c.refund().getProviderRequestId());
        } catch (ProviderUnavailableException | ApiException e) {
            tx.executeWithoutResult(s -> {
                refundService.lockIntentOf(refundId);
                RefundEntity r = refunds.findById(refundId).orElseThrow();
                Instant now = clock.instant();
                r.checked(now, now.plus(Backoff.nextStatusCheck(r.getCheckCount(), Duration.between(r.getCreatedAt(), now))));
            });
            return;
        }
        apply(refundId, seen, "status-check", null);
    }

    public void apply(UUID refundId, ProviderObservation seen, String source, UUID runId) {
        tx.executeWithoutResult(s -> {
            PaymentIntentEntity intent = refundService.lockIntentOf(refundId);
            RefundEntity refund = refunds.findById(refundId).orElseThrow();
            Instant now = clock.instant();
            ExceptionRecorder.Refs refs = Refs.refund(intent.getId(), refundId, refund.getCurrency(), runId);
            if (refund.getStatus().isFinal()) {
                boolean contradicts = seen.state().isFinal()
                        && ((refund.getStatus() == RefundStatus.SUCCEEDED) != (seen.state() == ProviderObservation.State.COMPLETED));
                if (contradicts && !refund.isManual()) {
                    exceptions.raise(ExceptionType.REFUND_STATUS_MISMATCH, "refund:" + refundId, null, refs,
                            seen.providerTransactionId(), refund.getAmountMinor(), seen.amountMinor(),
                            "provider reports " + seen.rawStatus() + " for a " + refund.getStatus() + " refund (" + source + ")");
                }
                return;
            }
            RefundStatus next = RefundRules.afterObservation(refund.getStatus(), seen);
            if (next == RefundStatus.SUCCEEDED && seen.amountMinor() != null && seen.amountMinor() != refund.getAmountMinor()) {
                exceptions.raise(ExceptionType.AMOUNT_MISMATCH, "refund:" + refundId, null, refs, seen.providerTransactionId(),
                        refund.getAmountMinor(), seen.amountMinor(), "refund completed for another amount (" + source + ")");
                next = null;
            }
            refund.recordProvider(seen.rawStatus(), seen.providerTransactionId(), seen.failureCode(), seen.failureMessage());
            if (next != null) {
                refund.moveTo(next, now);
            }
            refund.checked(now, now.plus(Backoff.nextStatusCheck(refund.getCheckCount(), Duration.between(refund.getCreatedAt(), now))));
            if (next == RefundStatus.SUCCEEDED) {
                PaymentAttemptEntity attempt = attempts.findById(refund.getAttemptId()).orElseThrow();
                ledger.post(Postings.refund(refundId, refund.getMerchantId(), attempt.getProviderAccountId(), refund.getCurrency(),
                        refund.getAmountMinor(), intent.getExternalReference()), "system");
                refundService.refreshIntent(intent, source, "refund " + refundId + " succeeded");
                events.refund(refund, intent, Events.REFUND_SUCCEEDED);
            } else if (next == RefundStatus.FAILED) {
                refundService.refreshIntent(intent, source, "refund " + refundId + " failed");
                events.refund(refund, intent, Events.REFUND_FAILED);
            }
        });
    }

    @Recurring(id = "refund-status-checks", interval = "PT1M")
    @Job(name = "Due refund status checks and lost submissions")
    public void checkDue() {
        for (UUID id : refunds.findIdsDueForCheck(AWAITING, clock.instant(), PageRequest.of(0, 100))) {
            check(id);
        }
        // resubmitting is safe: the provider refund id is stable (PawaPay answers DUPLICATE_IGNORED)
        for (UUID id : refunds.findIdsByStatusUpdatedBefore(RefundStatus.APPROVED, clock.instant().minusSeconds(120), PageRequest.of(0, 50))) {
            submit(id);
        }
    }

    private Ctx load(UUID refundId) {
        RefundEntity refund = refunds.findById(refundId).orElse(null);
        if (refund == null) {
            return null;
        }
        PaymentAttemptEntity attempt = attempts.findById(refund.getAttemptId()).orElseThrow();
        return new Ctx(refund, attempt, accounts.findById(attempt.getProviderAccountId()).orElseThrow());
    }

    PaymentIntentEntity intentOf(RefundEntity refund) {
        return intents.findById(refund.getIntentId()).orElseThrow();
    }
}
