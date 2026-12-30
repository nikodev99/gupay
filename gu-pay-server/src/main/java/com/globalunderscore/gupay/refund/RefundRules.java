package com.globalunderscore.gupay.refund;

import com.globalunderscore.gupay.payment.PaymentStatus;
import com.globalunderscore.gupay.provider.ProviderObservation;
import java.util.Collection;

/** Refund amounts and the intent status they imply. Pure functions. */
public final class RefundRules {

    public record RefundSnapshot(long amountMinor, RefundStatus status) {
    }

    private RefundRules() {
    }

    /** What can still be refunded: collected minus every refund that is not failed or rejected. */
    public static long refundable(long capturedMinor, Collection<RefundSnapshot> refunds) {
        long reserved = refunds.stream().filter(r -> r.status().reservesAmount()).mapToLong(RefundSnapshot::amountMinor).sum();
        return Math.max(0, capturedMinor - reserved);
    }

    public static long refundedSucceeded(Collection<RefundSnapshot> refunds) {
        return refunds.stream().filter(r -> r.status() == RefundStatus.SUCCEEDED).mapToLong(RefundSnapshot::amountMinor).sum();
    }

    /** Status of a collected intent given its refunds. */
    public static PaymentStatus intentStatus(long capturedMinor, Collection<RefundSnapshot> refunds) {
        if (refunds.stream().anyMatch(r -> r.status().inFlight())) {
            return PaymentStatus.REFUND_PENDING;
        }
        long refunded = refundedSucceeded(refunds);
        if (refunded >= capturedMinor && capturedMinor > 0) {
            return PaymentStatus.REFUNDED;
        }
        return refunded > 0 ? PaymentStatus.PARTIALLY_REFUNDED : PaymentStatus.SUCCEEDED;
    }

    /** Refund status after a provider observation; null = no change. */
    public static RefundStatus afterObservation(RefundStatus current, ProviderObservation seen) {
        if (current.isFinal()) {
            return null;
        }
        RefundStatus target = switch (seen.state()) {
            case COMPLETED -> RefundStatus.SUCCEEDED;
            case FAILED -> RefundStatus.FAILED;
            case ACCEPTED, ENQUEUED -> RefundStatus.SUBMITTED;
            case PROCESSING -> RefundStatus.PROCESSING;
            case IN_RECONCILIATION -> RefundStatus.IN_RECONCILIATION;
            case NOT_FOUND -> current == RefundStatus.UNKNOWN ? RefundStatus.FAILED : null;
            case UNRECOGNISED -> null;
        };
        return target != null && target != current && current.canMoveTo(target) ? target : null;
    }
}
