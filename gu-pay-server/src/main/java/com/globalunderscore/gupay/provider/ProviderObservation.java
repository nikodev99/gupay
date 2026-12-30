package com.globalunderscore.gupay.provider;

/**
 * What a provider says about one transaction (status check or verified callback), normalized.
 * Amount is in minor units and null when the provider did not return it (NOT_FOUND, rejection).
 */
public record ProviderObservation(
        State state,
        String rawStatus,
        Long amountMinor,
        String currency,
        String providerTransactionId,
        String failureCode,
        String failureMessage) {

    public enum State {
        ACCEPTED,
        ENQUEUED,
        PROCESSING,
        IN_RECONCILIATION,
        COMPLETED,
        FAILED,
        /** The provider has no such transaction. */
        NOT_FOUND,
        /** A status we do not know: never guessed, sent to a person. */
        UNRECOGNISED;

        public boolean isFinal() {
            return this == COMPLETED || this == FAILED;
        }
    }

    public static ProviderObservation notFound() {
        return new ProviderObservation(State.NOT_FOUND, "NOT_FOUND", null, null, null, null, null);
    }
}
