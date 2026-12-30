package com.globalunderscore.gupay.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.provider.ProviderObservation;
import com.globalunderscore.gupay.provider.ProviderObservation.State;
import com.globalunderscore.gupay.reconciliation.ExceptionType;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PaymentRulesTest {

    private final AttemptResolver resolver = new AttemptResolver(Duration.ofMinutes(2));

    private static ProviderObservation seen(State state, Long amount, String currency) {
        return new ProviderObservation(state, state.name(), amount, currency, "TX1", null, null);
    }

    @Test
    void terminalIntentsNeverMove() {
        for (PaymentStatus terminal : new PaymentStatus[]{PaymentStatus.FAILED, PaymentStatus.EXPIRED, PaymentStatus.CANCELLED,
                PaymentStatus.REFUNDED}) {
            assertTrue(terminal.isTerminal());
            for (PaymentStatus any : PaymentStatus.values()) {
                assertFalse(terminal.canMoveTo(any), terminal + " -> " + any);
            }
        }
        assertFalse(PaymentStatus.SUCCEEDED.canMoveTo(PaymentStatus.PENDING));
        assertFalse(PaymentStatus.SUCCEEDED.canMoveTo(PaymentStatus.FAILED));
        assertTrue(PaymentStatus.REQUIRES_CUSTOMER_ACTION.canMoveTo(PaymentStatus.CREATED));
    }

    @Test
    void completedWithTheRightAmountSucceeds() {
        var d = resolver.resolve(AttemptStatus.SUBMITTED, seen(State.COMPLETED, 15_000L, "XAF"), 15_000, "XAF", Duration.ofMinutes(1));
        assertEquals(AttemptStatus.SUCCEEDED, d.next());
        assertNull(d.exception());
    }

    @Test
    void completedWithAnotherAmountNeedsAttention() {
        var d = resolver.resolve(AttemptStatus.SUBMITTED, seen(State.COMPLETED, 1_500L, "XAF"), 15_000, "XAF", Duration.ofMinutes(1));
        assertEquals(AttemptStatus.NEEDS_ATTENTION, d.next());
        assertEquals(ExceptionType.AMOUNT_MISMATCH, d.exception());
        var c = resolver.resolve(AttemptStatus.PROCESSING, seen(State.COMPLETED, 15_000L, "XOF"), 15_000, "XAF", Duration.ofMinutes(1));
        assertEquals(ExceptionType.CURRENCY_MISMATCH, c.exception());
    }

    @Test
    void lateOrDuplicateResultsNeverChangeAFinalAttempt() {
        var duplicate = resolver.resolve(AttemptStatus.SUCCEEDED, seen(State.COMPLETED, 15_000L, "XAF"), 15_000, "XAF", Duration.ofHours(1));
        assertEquals(AttemptStatus.SUCCEEDED, duplicate.next());
        assertNull(duplicate.exception());
        var late = resolver.resolve(AttemptStatus.FAILED, seen(State.COMPLETED, 15_000L, "XAF"), 15_000, "XAF", Duration.ofHours(1));
        assertEquals(AttemptStatus.FAILED, late.next());
        assertEquals(ExceptionType.LATE_PROVIDER_RESULT, late.exception());
        var outOfOrder = resolver.resolve(AttemptStatus.PROCESSING, seen(State.ACCEPTED, null, null), 15_000, "XAF", Duration.ofMinutes(1));
        assertEquals(AttemptStatus.PROCESSING, outOfOrder.next());
    }

    @Test
    void notFoundFailsOnlyWhatNeverReachedTheProvider() {
        var early = resolver.resolve(AttemptStatus.UNKNOWN, ProviderObservation.notFound(), 15_000, "XAF", Duration.ofSeconds(30));
        assertEquals(AttemptStatus.UNKNOWN, early.next());
        var later = resolver.resolve(AttemptStatus.UNKNOWN, ProviderObservation.notFound(), 15_000, "XAF", Duration.ofMinutes(3));
        assertEquals(AttemptStatus.FAILED, later.next());
        var accepted = resolver.resolve(AttemptStatus.SUBMITTED, ProviderObservation.notFound(), 15_000, "XAF", Duration.ofMinutes(3));
        assertEquals(AttemptStatus.NEEDS_ATTENTION, accepted.next());
        assertEquals(ExceptionType.MISSING_AT_PROVIDER, accepted.exception());
        var vanished = resolver.resolve(AttemptStatus.SUCCEEDED, ProviderObservation.notFound(), 15_000, "XAF", Duration.ofDays(1));
        assertEquals(ExceptionType.MISSING_AT_PROVIDER, vanished.exception());
    }

    @Test
    void unknownStatusIsNeverGuessed() {
        var d = resolver.resolve(AttemptStatus.SUBMITTED, seen(State.UNRECOGNISED, null, null), 15_000, "XAF", Duration.ofMinutes(1));
        assertEquals(AttemptStatus.NEEDS_ATTENTION, d.next());
    }

    @Test
    void intentFollowsItsAttemptAndAllowsRetries() {
        Instant now = Instant.parse("2026-12-23T10:00:00Z");
        Instant later = now.plusSeconds(600);
        assertEquals(PaymentStatus.REQUIRES_CUSTOMER_ACTION, IntentRules.afterAttempt(AttemptStatus.SUBMITTED, 1, 5, now, later));
        assertEquals(PaymentStatus.CREATED, IntentRules.afterAttempt(AttemptStatus.FAILED, 1, 5, now, later));
        assertEquals(PaymentStatus.FAILED, IntentRules.afterAttempt(AttemptStatus.FAILED, 5, 5, now, later));
        assertEquals(PaymentStatus.EXPIRED, IntentRules.afterAttempt(AttemptStatus.FAILED, 1, 5, later, later));
        assertEquals(PaymentStatus.PENDING, IntentRules.afterAttempt(AttemptStatus.NEEDS_ATTENTION, 1, 5, now, later));
    }

    @Test
    void creationValidationCollectsEveryError() {
        ApiException.Validation v = new ApiException.Validation();
        IntentRules.validateCreation(v, "FMS 2026", 0, "XYZ", "CG", " ", "", null, Map.of("ok", "x", "9bad", "y"));
        ApiException e = assertThrows(ApiException.class, v::throwIfAny);
        assertEquals(422, e.status());
        Set<String> fields = new java.util.HashSet<>();
        e.fieldErrors().forEach(f -> fields.add(f.field()));
        assertTrue(fields.containsAll(Set.of("externalReference", "amountMinor", "currency", "country", "description",
                "customer.reference", "metadata.9bad")), fields.toString());
    }

    @Test
    void returnUrlMustUseARegisteredOrigin() {
        ApiException.Validation ok = new ApiException.Validation();
        IntentRules.validateReturnUrl(ok, "returnUrl", "https://fms.globalunderscore.com/abonnement/retour",
                Set.of("https://fms.globalunderscore.com"));
        ok.throwIfAny();
        ApiException.Validation bad = new ApiException.Validation();
        IntentRules.validateReturnUrl(bad, "returnUrl", "https://evil.example/x", Set.of("https://fms.globalunderscore.com"));
        assertThrows(ApiException.class, bad::throwIfAny);
        assertThrows(ApiException.class, () -> IntentRules.ttl(2, Duration.ofMinutes(30)));
        assertEquals(Duration.ofMinutes(30), IntentRules.ttl(null, Duration.ofMinutes(30)));
        assertThrows(ApiException.class, () -> IntentRules.validateIdempotencyKey("short"));
    }
}
