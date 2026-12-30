package com.globalunderscore.gupay.payment;

import java.time.Clock;
import java.util.UUID;
import org.jobrunr.jobs.annotations.Job;
import org.jobrunr.jobs.annotations.Recurring;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/** Recurring payment work: status checks that are due (callbacks lost or late) and link expiry. */
@Component
public class PaymentJobs {

    private final PaymentAttemptRepository attempts;
    private final PaymentIntentRepository intents;
    private final PaymentOrchestrator orchestrator;
    private final Clock clock;

    public PaymentJobs(PaymentAttemptRepository attempts, PaymentIntentRepository intents, PaymentOrchestrator orchestrator,
                       Clock clock) {
        this.attempts = attempts;
        this.intents = intents;
        this.orchestrator = orchestrator;
        this.clock = clock;
    }

    @Recurring(id = "payment-status-checks", interval = "PT30S")
    @Job(name = "Due payment status checks")
    public void checkDue() {
        for (UUID id : attempts.findIdsDueForCheck(PaymentOrchestrator.FINAL, clock.instant(), PageRequest.of(0, 100))) {
            orchestrator.checkAndApply(id, "status-check", null);
        }
    }

    @Recurring(id = "payment-expiry", interval = "PT1M")
    @Job(name = "Expire checkout links")
    public void expireDue() {
        for (UUID id : intents.findIdsByStatusExpiringBefore(PaymentStatus.CREATED, clock.instant(), PageRequest.of(0, 200))) {
            orchestrator.expire(id);
        }
    }
}
