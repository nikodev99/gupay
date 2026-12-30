package com.globalunderscore.gupay.payment;

import com.globalunderscore.gupay.provider.ProviderObservation;
import com.globalunderscore.gupay.provider.ProviderObservation.State;
import com.globalunderscore.gupay.reconciliation.ExceptionType;

import java.time.Duration;

/**
 * Decides what a provider observation means for an attempt. Pure function: the orchestrator persists the decision.
 *
 * <ul>
 *   <li>Success needs COMPLETED <b>and</b> the amount and currency we asked for; otherwise NEEDS_ATTENTION.</li>
 *   <li>A final attempt never changes; a contradicting final answer becomes an exception.</li>
 *   <li>NOT_FOUND fails an attempt only if the provider never accepted it and the grace period has passed
 *       (PawaPay: "NOT_FOUND ... safe to mark FAILED"). After an acceptance it is a serious discrepancy.</li>
 *   <li>Out-of-order intermediate statuses (PROCESSING after IN_RECONCILIATION...) are ignored unless allowed.</li>
 * </ul>
 */
public final class AttemptResolver {

    public record Decision(AttemptStatus next, ExceptionType exception, String reason) {

        public boolean changes(AttemptStatus current) {
            return next != current;
        }
    }

    private final Duration notFoundGrace;

    public AttemptResolver(Duration notFoundGrace) {
        this.notFoundGrace = notFoundGrace;
    }

    public Decision resolve(AttemptStatus current, ProviderObservation seen, long expectedMinor, String expectedCurrency,
                            Duration sinceCreation) {
        if (current.isFinal()) {
            boolean contradicts = seen.state().isFinal()
                    && ((current == AttemptStatus.SUCCEEDED) != (seen.state() == ProviderObservation.State.COMPLETED));
            boolean vanished = current == AttemptStatus.SUCCEEDED && seen.state() == State.NOT_FOUND;
            if (contradicts) {
                return new Decision(current, ExceptionType.LATE_PROVIDER_RESULT,
                        "provider now reports " + seen.rawStatus() + " for a " + current + " attempt");
            }
            if (vanished) {
                return new Decision(current, ExceptionType.MISSING_AT_PROVIDER, "provider no longer knows a succeeded attempt");
            }
            if (current == AttemptStatus.SUCCEEDED && seen.state() == State.COMPLETED) {
                if (seen.currency() != null && !seen.currency().equals(expectedCurrency)) {
                    return new Decision(current, ExceptionType.CURRENCY_MISMATCH, "provider currency " + seen.currency());
                }
                if (seen.amountMinor() != null && seen.amountMinor() != expectedMinor) {
                    return new Decision(current, ExceptionType.AMOUNT_MISMATCH, "provider amount " + seen.amountMinor());
                }
            }
            return new Decision(current, null, "already final");
        }
        return switch (seen.state()) {
            case COMPLETED -> completed(current, seen, expectedMinor, expectedCurrency);
            case FAILED -> new Decision(AttemptStatus.FAILED, null,
                    "provider failure " + (seen.failureCode() == null ? "" : seen.failureCode()));
            case ACCEPTED, ENQUEUED -> move(current, AttemptStatus.SUBMITTED, "accepted by the provider");
            case PROCESSING -> move(current, AttemptStatus.PROCESSING, "processing at the provider");
            case IN_RECONCILIATION -> move(current, AttemptStatus.IN_RECONCILIATION, "provider reconciliation");
            case NOT_FOUND -> notFound(current, sinceCreation);
            case UNRECOGNISED -> move(current, AttemptStatus.NEEDS_ATTENTION, "unrecognised provider status " + seen.rawStatus());
        };
    }

    private Decision completed(AttemptStatus current, ProviderObservation seen, long expectedMinor, String expectedCurrency) {
        if (seen.currency() == null || !seen.currency().equals(expectedCurrency)) {
            return move(current, AttemptStatus.NEEDS_ATTENTION, ExceptionType.CURRENCY_MISMATCH,
                    "completed in " + seen.currency() + " instead of " + expectedCurrency);
        }
        if (seen.amountMinor() == null || seen.amountMinor() != expectedMinor) {
            return move(current, AttemptStatus.NEEDS_ATTENTION, ExceptionType.AMOUNT_MISMATCH,
                    "completed for " + seen.amountMinor() + " instead of " + expectedMinor);
        }
        return new Decision(AttemptStatus.SUCCEEDED, null, "completed at the provider");
    }

    private Decision notFound(AttemptStatus current, Duration sinceCreation) {
        boolean neverAccepted = current == AttemptStatus.CREATED || current == AttemptStatus.UNKNOWN;
        if (neverAccepted) {
            if (sinceCreation.compareTo(notFoundGrace) >= 0) {
                return new Decision(AttemptStatus.FAILED, null, "never reached the provider");
            }
            return new Decision(current, null, "not yet visible at the provider");
        }
        return move(current, AttemptStatus.NEEDS_ATTENTION, ExceptionType.MISSING_AT_PROVIDER,
                "accepted earlier but unknown to the provider now");
    }

    private static Decision move(AttemptStatus current, AttemptStatus target, String reason) {
        return move(current, target, null, reason);
    }

    private static Decision move(AttemptStatus current, AttemptStatus target, ExceptionType exception, String reason) {
        if (current == target || !current.canMoveTo(target)) {
            return new Decision(current, exception, current == target ? "unchanged" : "out-of-order " + target + " ignored");
        }
        return new Decision(target, exception, reason);
    }
}
