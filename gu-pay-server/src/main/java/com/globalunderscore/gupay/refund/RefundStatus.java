package com.globalunderscore.gupay.refund;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum RefundStatus {
    PENDING_APPROVAL,
    APPROVED,
    SUBMITTED,
    PROCESSING,
    IN_RECONCILIATION,
    UNKNOWN,
    /** The provider cannot refund this way: finance pays back outside GU Pay and records the evidence. */
    MANUAL_REQUIRED,
    SUCCEEDED,
    FAILED,
    REJECTED;

    private static final Map<RefundStatus, Set<RefundStatus>> NEXT = Map.of(
            PENDING_APPROVAL, EnumSet.of(APPROVED, REJECTED),
            APPROVED, EnumSet.of(SUBMITTED, UNKNOWN, FAILED, MANUAL_REQUIRED),
            SUBMITTED, EnumSet.of(PROCESSING, IN_RECONCILIATION, SUCCEEDED, FAILED),
            PROCESSING, EnumSet.of(IN_RECONCILIATION, SUCCEEDED, FAILED),
            IN_RECONCILIATION, EnumSet.of(PROCESSING, SUCCEEDED, FAILED),
            UNKNOWN, EnumSet.of(SUBMITTED, PROCESSING, IN_RECONCILIATION, SUCCEEDED, FAILED),
            MANUAL_REQUIRED, EnumSet.of(SUCCEEDED, FAILED),
            SUCCEEDED, EnumSet.noneOf(RefundStatus.class),
            FAILED, EnumSet.noneOf(RefundStatus.class),
            REJECTED, EnumSet.noneOf(RefundStatus.class));

    public boolean canMoveTo(RefundStatus next) {
        return NEXT.get(this).contains(next);
    }

    public boolean isFinal() {
        return NEXT.get(this).isEmpty();
    }

    /** Reserves part of the refundable amount. */
    public boolean reservesAmount() {
        return this != FAILED && this != REJECTED;
    }

    /** Money is moving back (or about to): the intent shows REFUND_PENDING. */
    public boolean inFlight() {
        return this == APPROVED || this == SUBMITTED || this == PROCESSING || this == IN_RECONCILIATION
                || this == UNKNOWN || this == MANUAL_REQUIRED;
    }

    /** Being checked with the provider. */
    public boolean awaitsProvider() {
        return this == SUBMITTED || this == PROCESSING || this == IN_RECONCILIATION || this == UNKNOWN;
    }
}
