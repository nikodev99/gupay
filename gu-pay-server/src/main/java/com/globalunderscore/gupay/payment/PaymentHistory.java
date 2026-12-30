package com.globalunderscore.gupay.payment;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Appends to the immutable status history of intents and attempts. */
@Component
public class PaymentHistory {

    private final PaymentStatusChangeRepository repository;
    private final Clock clock;

    public PaymentHistory(PaymentStatusChangeRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void intent(UUID intentId, Enum<?> from, Enum<?> to, String reason, String actor) {
        if (from == to) {
            return;
        }
        repository.save(new PaymentStatusChangeEntity(intentId, null, from == null ? null : from.name(), to.name(), reason, actor,
                clock.instant()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void attempt(UUID intentId, UUID attemptId, Enum<?> from, Enum<?> to, String reason, String actor) {
        if (from == to) {
            return;
        }
        repository.save(new PaymentStatusChangeEntity(intentId, attemptId, from == null ? null : from.name(), to.name(), reason,
                actor, clock.instant()));
    }
}
