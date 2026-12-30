package com.globalunderscore.gupay.provider.pawapay;

import com.globalunderscore.gupay.provider.ProviderObservation.State;

/** PawaPay v2 statuses → GU Pay's normalised states. Anything unknown is UNRECOGNISED, never guessed. */
final class PawaPayStatuses {

    private PawaPayStatuses() {
    }

    /** Deposit / refund status in a status check or a callback. */
    static State transaction(String status) {
        if (status == null) {
            return State.UNRECOGNISED;
        }
        return switch (status) {
            case "ACCEPTED" -> State.ACCEPTED;
            case "ENQUEUED" -> State.ENQUEUED;
            case "PROCESSING" -> State.PROCESSING;
            case "IN_RECONCILIATION" -> State.IN_RECONCILIATION;
            case "COMPLETED" -> State.COMPLETED;
            case "FAILED" -> State.FAILED;
            default -> State.UNRECOGNISED;
        };
    }

    /** Failure codes of an initiation REJECTED that mean the operation is not possible this way at all. */
    static boolean refundNotSupported(String failureCode) {
        return "REFUNDS_NOT_ALLOWED".equals(failureCode) || "INVALID_STATE".equals(failureCode);
    }

    /** Failure codes of a deposit initiation REJECTED caused by the payer's input (shown to the payer). */
    static boolean payerCorrectable(String failureCode) {
        return "INVALID_PHONE_NUMBER".equals(failureCode) || "AMOUNT_OUT_OF_BOUNDS".equals(failureCode)
                || "INVALID_PROVIDER".equals(failureCode) || "PROVIDER_TEMPORARILY_UNAVAILABLE".equals(failureCode);
    }
}
