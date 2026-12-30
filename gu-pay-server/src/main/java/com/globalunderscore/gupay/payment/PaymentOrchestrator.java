package com.globalunderscore.gupay.payment;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.ledger.LedgerService;
import com.globalunderscore.gupay.ledger.Postings;
import com.globalunderscore.gupay.merchant.*;
import com.globalunderscore.gupay.platform.Backoff;
import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.provider.PaymentProvider;
import com.globalunderscore.gupay.provider.PaymentProvider.*;
import com.globalunderscore.gupay.provider.ProviderObservation;
import com.globalunderscore.gupay.provider.ProviderRegistry;
import com.globalunderscore.gupay.reconciliation.ExceptionRecorder;
import com.globalunderscore.gupay.reconciliation.ExceptionRecorder.Refs;
import com.globalunderscore.gupay.reconciliation.ExceptionType;
import com.globalunderscore.gupay.webhook.Events;
import org.jobrunr.jobs.annotations.Job;
import org.jobrunr.scheduling.JobScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Drives attempts with the provider. Rules:
 * <ul>
 *   <li>no database transaction is open during a provider call: load (short tx) → call → apply (short tx);</li>
 *   <li>every change of an intent or its attempts happens under the intent's row lock;</li>
 *   <li>success only from a provider status check (a callback only triggers the check), with amount and currency
 *       matching — see {@link AttemptResolver};</li>
 *   <li>success posts the ledger entry and writes the payment.succeeded event in the same transaction.</li>
 * </ul>
 */
@Service
public class PaymentOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(PaymentOrchestrator.class);
    public static final Set<AttemptStatus> FINAL = EnumSet.of(AttemptStatus.SUCCEEDED, AttemptStatus.FAILED);

    public enum Applied { CHANGED, UNCHANGED, EXCEPTION, PROVIDER_UNAVAILABLE }

    private record Ctx(PaymentAttemptEntity attempt, PaymentIntentEntity intent, ProviderAccountEntity account,
                       MerchantEntity merchant) {
    }

    private final PaymentIntentRepository intents;
    private final PaymentAttemptRepository attempts;
    private final MerchantRepository merchants;
    private final ProviderAccountRepository accounts;
    private final FeeRuleRepository feeRules;
    private final ProviderRegistry registry;
    private final AttemptResolver resolver;
    private final PaymentHistory history;
    private final PaymentEvents events;
    private final LedgerService ledger;
    private final ExceptionRecorder exceptions;
    private final SecretCipher cipher;
    private final JobScheduler jobs;
    private final TransactionTemplate tx;
    private final GuPayProperties props;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public PaymentOrchestrator(PaymentIntentRepository intents, PaymentAttemptRepository attempts, MerchantRepository merchants,
                               ProviderAccountRepository accounts, FeeRuleRepository feeRules, ProviderRegistry registry,
                               AttemptResolver resolver, PaymentHistory history, PaymentEvents events, LedgerService ledger,
                               ExceptionRecorder exceptions, SecretCipher cipher, JobScheduler jobs, TransactionTemplate tx,
                               GuPayProperties props, Clock clock) {
        this.intents = intents;
        this.attempts = attempts;
        this.merchants = merchants;
        this.accounts = accounts;
        this.feeRules = feeRules;
        this.registry = registry;
        this.resolver = resolver;
        this.history = history;
        this.events = events;
        this.ledger = ledger;
        this.exceptions = exceptions;
        this.cipher = cipher;
        this.jobs = jobs;
        this.tx = tx;
        this.props = props;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------------------ submission

    /** Sends a CREATED attempt to its provider. Called right after the attempt's creation committed. */
    public void submit(UUID attemptId) {
        Ctx c = tx.execute(s -> load(attemptId));
        if (c == null || c.attempt().getStatus() != AttemptStatus.CREATED) {
            return;
        }
        PaymentProvider provider = registry.get(c.account().getProvider());
        Submission result;
        try {
            result = provider.initiateCollection(c.account(), new CollectionRequest(c.attempt().getProviderRequestId(),
                    cipher.decrypt(c.attempt().getPhoneCipher()), c.attempt().getProviderMethod(), c.attempt().getAmountMinor(),
                    c.attempt().getCurrency(), c.intent().getCountry(), c.merchant().getStatementDescriptor(),
                    c.intent().getId().toString()));
        } catch (ProviderUnavailableException e) {
            result = Submission.unknown(e.getMessage());
        } catch (ApiException e) {
            result = new Submission(Submission.Kind.REJECTED, null, e.code(), e.getMessage());
        } catch (IllegalArgumentException e) {
            result = new Submission(Submission.Kind.REJECTED, null, "INVALID_AMOUNT", e.getMessage());
        }
        Submission r = result;
        tx.executeWithoutResult(s -> applySubmission(attemptId, r));
    }

    private void applySubmission(UUID attemptId, Submission r) {
        PaymentIntentEntity intent = lockIntentOf(attemptId);
        PaymentAttemptEntity attempt = attempts.findById(attemptId).orElseThrow();
        if (attempt.getStatus() != AttemptStatus.CREATED) {
            return;
        }
        Instant now = clock.instant();
        switch (r.kind()) {
            case ACCEPTED, DUPLICATE -> {
                attempt.recordProvider(r.rawStatus(), null, null, null);
                move(intent, attempt, AttemptStatus.SUBMITTED, "accepted by the provider", "provider", now);
                attempt.scheduleCheck(now.plus(Backoff.nextStatusCheck(0, Duration.ZERO)));
            }
            case REJECTED, NOT_SUPPORTED -> {
                attempt.recordProvider(r.rawStatus(), null, r.failureCode(), r.failureMessage());
                move(intent, attempt, AttemptStatus.FAILED, "rejected by the provider: " + r.failureCode(), "provider", now);
            }
            case UNKNOWN -> {
                move(intent, attempt, AttemptStatus.UNKNOWN, "submission outcome unknown: " + r.failureMessage(), "system", now);
                attempt.scheduleCheck(now.plusSeconds(30));
            }
        }
        syncIntent(intent, attempt, "provider", now);
    }

    // ------------------------------------------------------------------------------------------ status checks

    @Job(name = "Check payment attempt %0", retries = 2)
    public void check(UUID attemptId) {
        checkAndApply(attemptId, "status-check", null);
    }

    /** Asks the provider and applies its answer. Safe to call any number of times, in any state. */
    public Applied checkAndApply(UUID attemptId, String source, UUID runId) {
        Ctx c = tx.execute(s -> load(attemptId));
        if (c == null) {
            return Applied.UNCHANGED;
        }
        ProviderObservation seen;
        try {
            seen = registry.get(c.account().getProvider()).collectionStatus(c.account(), c.attempt().getProviderRequestId());
        } catch (ProviderUnavailableException | ApiException e) {
            tx.executeWithoutResult(s -> {
                lockIntentOf(attemptId);
                PaymentAttemptEntity a = attempts.findById(attemptId).orElseThrow();
                Instant now = clock.instant();
                a.checked(now, now.plus(Backoff.nextStatusCheck(a.getCheckCount(), Duration.between(a.getCreatedAt(), now))));
            });
            log.info("status check of attempt {} postponed: {}", attemptId, e.getMessage());
            return Applied.PROVIDER_UNAVAILABLE;
        }
        return apply(attemptId, seen, source, runId);
    }

    /** Asks for a check soon, without creating several jobs for the same moment. */
    public void requestCheck(UUID attemptId, int checkCount) {
        UUID jobId = UUID.nameUUIDFromBytes((attemptId + ":" + checkCount).getBytes(StandardCharsets.UTF_8));
        jobs.<PaymentOrchestrator>enqueue(jobId, o -> o.check(attemptId));
    }

    public Applied apply(UUID attemptId, ProviderObservation seen, String source, UUID runId) {
        return tx.execute(s -> {
            PaymentIntentEntity intent = lockIntentOf(attemptId);
            PaymentAttemptEntity attempt = attempts.findById(attemptId).orElseThrow();
            Instant now = clock.instant();
            Duration age = Duration.between(attempt.getCreatedAt(), now);
            AttemptResolver.Decision d = resolver.resolve(attempt.getStatus(), seen, attempt.getAmountMinor(), attempt.getCurrency(), age);
            AttemptStatus next = d.next();
            boolean exception = false;
            String txId = seen.providerTransactionId();
            if (txId != null && attempt.getProviderTransactionId() == null
                    && attempts.findByProviderTransactionId(txId).stream().anyMatch(o -> !o.getId().equals(attemptId))) {
                exception = exceptions.raise(ExceptionType.DUPLICATE_TRANSACTION, "attempt:" + attemptId,
                        attempt.getProviderAccountId(), ExceptionRecorder.Refs.attempt(intent.getId(), attemptId, attempt.getCurrency(), runId),
                        txId, attempt.getAmountMinor(), seen.amountMinor(),
                        "provider transaction id already used by another attempt (" + source + ")");
                txId = null;
                if (next == AttemptStatus.SUCCEEDED) {
                    next = AttemptStatus.NEEDS_ATTENTION;
                }
            }
            if (d.exception() != null) {
                exception |= exceptions.raise(d.exception(), "attempt:" + attemptId, attempt.getProviderAccountId(),
                        Refs.attempt(intent.getId(), attemptId, attempt.getCurrency(), runId), seen.providerTransactionId(),
                        attempt.getAmountMinor(), seen.amountMinor(), d.reason() + " (" + source + ")");
            }
            boolean changed = false;
            if (!attempt.getStatus().isFinal()) {
                attempt.recordProvider(seen.rawStatus(), txId, seen.failureCode(), seen.failureMessage());
            }
            if (next != attempt.getStatus() && attempt.getStatus().canMoveTo(next)) {
                move(intent, attempt, next, d.reason(), source, now);
                changed = true;
            }
            attempt.checked(now, now.plus(Backoff.nextStatusCheck(attempt.getCheckCount(), age)));
            if (!attempt.getStatus().isFinal() && age.compareTo(props.reconciliation().stuckAfter()) > 0) {
                exception |= exceptions.raise(ExceptionType.STUCK_PENDING, "attempt:" + attemptId, attempt.getProviderAccountId(),
                        Refs.attempt(intent.getId(), attemptId, attempt.getCurrency(), runId), attempt.getProviderTransactionId(),
                        attempt.getAmountMinor(), null, "still " + attempt.getStatus() + " after " + age.toHours() + " h");
            }
            syncIntent(intent, attempt, source, now);
            return changed ? Applied.CHANGED : exception ? Applied.EXCEPTION : Applied.UNCHANGED;
        });
    }

    /** Final status decided by two administrators (ManualResolutionService), in their transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyManual(UUID attemptId, AttemptStatus target, String providerTransactionId, String actorRef, String reason) {
        if (!target.isFinal()) {
            throw new IllegalArgumentException("a manual resolution sets a final status");
        }
        PaymentIntentEntity intent = lockIntentOf(attemptId);
        PaymentAttemptEntity attempt = attempts.findById(attemptId).orElseThrow();
        if (attempt.getStatus().isFinal()) {
            throw ApiException.conflict("attempt_final", "This attempt already has a final status");
        }
        Instant now = clock.instant();
        attempt.recordProvider("MANUAL", providerTransactionId, target == AttemptStatus.FAILED ? "MANUAL_RESOLUTION" : null, reason);
        move(intent, attempt, target, "manual resolution: " + reason, actorRef, now);
        syncIntent(intent, attempt, actorRef, now);
    }

    // ------------------------------------------------------------------------------------------ expiry

    /** Expires an intent whose link timed out with no live attempt. A live attempt is never cut short. */
    public boolean expire(UUID intentId) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            PaymentIntentEntity intent = intents.lockById(intentId).orElseThrow();
            Instant now = clock.instant();
            if (intent.getStatus() != PaymentStatus.CREATED || !intent.isExpiredAt(now)
                    || attempts.findFirstByIntentIdAndStatusNotIn(intentId, FINAL).isPresent()) {
                return false;
            }
            PaymentStatus previous = intent.moveTo(PaymentStatus.EXPIRED, now);
            history.intent(intentId, previous, PaymentStatus.EXPIRED, "checkout link expired", "system");
            events.payment(intent, latestAttempt(intentId), Events.PAYMENT_EXPIRED);
            return true;
        }));
    }

    // ------------------------------------------------------------------------------------------ internals

    private void move(PaymentIntentEntity intent, PaymentAttemptEntity attempt, AttemptStatus next, String reason, String actor,
                      Instant now) {
        AttemptStatus previous = attempt.moveTo(next, now);
        history.attempt(intent.getId(), attempt.getId(), previous, next, reason, actor);
    }

    /** Intent status that follows from its current attempt; success posts the ledger and announces the payment. */
    private void syncIntent(PaymentIntentEntity intent, PaymentAttemptEntity attempt, String actor, Instant now) {
        if (intent.getStatus().isTerminal() || intent.getStatus().isCollected()) {
            return;
        }
        PaymentStatus target = IntentRules.afterAttempt(attempt.getStatus(), intent.getAttemptCount(), intent.getMaxAttempts(), now,
                intent.getExpiresAt());
        if (target == intent.getStatus()) {
            return;
        }
        if (target == PaymentStatus.SUCCEEDED) {
            PaymentStatus previous = intent.markSucceeded(now, expectedFee(attempt, now));
            history.intent(intent.getId(), previous, PaymentStatus.SUCCEEDED, "payment confirmed by the provider", actor);
            ledger.post(Postings.collection(attempt.getId(), intent.getMerchantId(), attempt.getProviderAccountId(),
                    intent.getCurrency(), attempt.getAmountMinor(), intent.getExternalReference()), "system");
            events.payment(intent, attempt, Events.PAYMENT_SUCCEEDED);
            return;
        }
        PaymentStatus previous = intent.moveTo(target, now);
        history.intent(intent.getId(), previous, target, "attempt " + attempt.getAttemptNo() + " is " + attempt.getStatus(), actor);
        if (target == PaymentStatus.FAILED) {
            events.payment(intent, attempt, Events.PAYMENT_FAILED);
        } else if (target == PaymentStatus.EXPIRED) {
            events.payment(intent, attempt, Events.PAYMENT_EXPIRED);
        }
    }

    private Long expectedFee(PaymentAttemptEntity attempt, Instant now) {
        LocalDate day = LocalDate.ofInstant(now, ZoneId.of(props.reconciliation().zone()));
        return feeRules.findByProviderAccountIdAndOperationAndCurrency(attempt.getProviderAccountId(), "COLLECTION",
                        attempt.getCurrency()).stream()
                .filter(rule -> rule.appliesTo(attempt.getProviderMethod(), day))
                .findFirst()
                .map(rule -> FeeCalculator.expectedFee(attempt.getAmountMinor(), rule.getPercentBps(), rule.getFixedMinor()))
                .orElse(null);
    }

    private PaymentIntentEntity lockIntentOf(UUID attemptId) {
        UUID intentId = attempts.findIntentId(attemptId).orElseThrow(() -> ApiException.notFound("Attempt"));
        return intents.lockById(intentId).orElseThrow();
    }

    private Ctx load(UUID attemptId) {
        PaymentAttemptEntity attempt = attempts.findById(attemptId).orElse(null);
        if (attempt == null) {
            return null;
        }
        PaymentIntentEntity intent = intents.findById(attempt.getIntentId()).orElseThrow();
        ProviderAccountEntity account = accounts.findById(attempt.getProviderAccountId()).orElseThrow();
        MerchantEntity merchant = merchants.findById(intent.getMerchantId()).orElseThrow();
        return new Ctx(attempt, intent, account, merchant);
    }

    PaymentAttemptEntity latestAttempt(UUID intentId) {
        var list = attempts.findByIntentIdOrderByAttemptNo(intentId);
        return list.isEmpty() ? null : list.get(list.size() - 1);
    }
}
