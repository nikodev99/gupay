package com.globalunderscore.gupay.payment;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Status of one provider try. Only SUCCEEDED and FAILED are final. */
public enum AttemptStatus {
    /** Persisted, not yet sent to the provider. */
    CREATED,
    /** Accepted by the provider: the payer must approve on the phone. */
    SUBMITTED,
    PROCESSING,
    /** Provider is determining the final result itself (PawaPay IN_RECONCILIATION). */
    IN_RECONCILIATION,
    /** The submission's outcome is unknown (timeout, 5xx): status check pending. */
    UNKNOWN,
    /** Provider answer contradicts our record (amount, currency, missing after acceptance): a person must look. */
    NEEDS_ATTENTION,
    SUCCEEDED,
    FAILED;

    private static final Set<AttemptStatus> ANY_OPEN = EnumSet.of(PROCESSING, IN_RECONCILIATION, NEEDS_ATTENTION, SUCCEEDED, FAILED);

    private static final Map<AttemptStatus, Set<AttemptStatus>> NEXT = Map.of(
            CREATED, EnumSet.of(SUBMITTED, PROCESSING, IN_RECONCILIATION, UNKNOWN, NEEDS_ATTENTION, SUCCEEDED, FAILED),
            SUBMITTED, ANY_OPEN,
            PROCESSING, EnumSet.of(IN_RECONCILIATION, NEEDS_ATTENTION, SUCCEEDED, FAILED),
            IN_RECONCILIATION, EnumSet.of(PROCESSING, NEEDS_ATTENTION, SUCCEEDED, FAILED),
            UNKNOWN, EnumSet.of(SUBMITTED, PROCESSING, IN_RECONCILIATION, NEEDS_ATTENTION, SUCCEEDED, FAILED),
            NEEDS_ATTENTION, EnumSet.of(PROCESSING, IN_RECONCILIATION, SUCCEEDED, FAILED),
            SUCCEEDED, EnumSet.noneOf(AttemptStatus.class),
            FAILED, EnumSet.noneOf(AttemptStatus.class));

    public boolean canMoveTo(AttemptStatus next) {
        return NEXT.get(this).contains(next);
    }

    public boolean isFinal() {
        return this == SUCCEEDED || this == FAILED;
    }
}
