package com.globalunderscore.gupay.payment;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Status of a payment intent, as seen by the calling application. Terminal statuses never change again:
 * a late or duplicated provider message after FAILED/EXPIRED/CANCELLED/REFUNDED is recorded as a reconciliation
 * exception instead.
 */
public enum PaymentStatus {
    CREATED,
    REQUIRES_CUSTOMER_ACTION,
    PENDING,
    SUCCEEDED,
    FAILED,
    EXPIRED,
    CANCELLED,
    REFUND_PENDING,
    PARTIALLY_REFUNDED,
    REFUNDED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> NEXT = Map.of(
            CREATED, EnumSet.of(REQUIRES_CUSTOMER_ACTION, PENDING, SUCCEEDED, FAILED, EXPIRED, CANCELLED),
            REQUIRES_CUSTOMER_ACTION, EnumSet.of(PENDING, SUCCEEDED, CREATED, FAILED, EXPIRED),
            PENDING, EnumSet.of(REQUIRES_CUSTOMER_ACTION, SUCCEEDED, CREATED, FAILED, EXPIRED),
            SUCCEEDED, EnumSet.of(REFUND_PENDING, PARTIALLY_REFUNDED, REFUNDED),
            REFUND_PENDING, EnumSet.of(SUCCEEDED, PARTIALLY_REFUNDED, REFUNDED),
            PARTIALLY_REFUNDED, EnumSet.of(REFUND_PENDING, REFUNDED),
            FAILED, EnumSet.noneOf(PaymentStatus.class),
            EXPIRED, EnumSet.noneOf(PaymentStatus.class),
            CANCELLED, EnumSet.noneOf(PaymentStatus.class),
            REFUNDED, EnumSet.noneOf(PaymentStatus.class));

    public boolean canMoveTo(PaymentStatus next) {
        return NEXT.get(this).contains(next);
    }

    public boolean isTerminal() {
        return NEXT.get(this).isEmpty();
    }

    /** Money was collected (whatever happened with refunds since). */
    public boolean isCollected() {
        return this == SUCCEEDED || this == REFUND_PENDING || this == PARTIALLY_REFUNDED || this == REFUNDED;
    }

    /** The payer may still start a try. */
    public boolean acceptsAttempt() {
        return this == CREATED;
    }
}
