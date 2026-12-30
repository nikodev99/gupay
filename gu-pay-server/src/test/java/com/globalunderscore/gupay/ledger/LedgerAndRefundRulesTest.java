package com.globalunderscore.gupay.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.globalunderscore.gupay.ledger.Posting.AccountType;
import com.globalunderscore.gupay.merchant.FeeCalculator;
import com.globalunderscore.gupay.payment.PaymentStatus;
import com.globalunderscore.gupay.provider.ProviderObservation;
import com.globalunderscore.gupay.provider.ProviderObservation.State;
import com.globalunderscore.gupay.refund.RefundRules;
import com.globalunderscore.gupay.refund.RefundRules.RefundSnapshot;
import com.globalunderscore.gupay.refund.RefundStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LedgerAndRefundRulesTest {

    private final UUID merchant = UUID.randomUUID();
    private final UUID account = UUID.randomUUID();

    @Test
    void collectionMovesGrossIntoTheProviderWallet() {
        Posting p = Postings.collection(UUID.randomUUID(), merchant, account, "XAF", 15_000, "FMS-2026-000042");
        assertEquals(2, p.lines().size());
        assertEquals(AccountType.PROVIDER_WALLET, p.lines().get(0).account().type());
        assertEquals(15_000L, p.lines().get(0).debitMinor());
        assertEquals(AccountType.MERCHANT_COLLECTIONS, p.lines().get(1).account().type());
        assertEquals(15_000L, p.lines().get(1).creditMinor());
    }

    @Test
    void settlementWithBankFeeStaysBalanced() {
        Posting p = Postings.settlement(UUID.randomUUID(), merchant, account, "XAF", 100_000, 500, "S1");
        assertEquals(4, p.lines().size());
        Posting noFee = Postings.settlement(UUID.randomUUID(), merchant, account, "XAF", 100_000, 0, "S2");
        assertEquals(2, noFee.lines().size());
    }

    @Test
    void unbalancedOrMixedCurrencyPostingsAreRefused() {
        var wallet = Postings.key(merchant, account, AccountType.PROVIDER_WALLET, "XAF");
        var coll = Postings.key(merchant, account, AccountType.MERCHANT_COLLECTIONS, "XAF");
        var usd = Postings.key(merchant, account, AccountType.MERCHANT_COLLECTIONS, "USD");
        assertThrows(IllegalArgumentException.class,
                () -> Posting.builder("X", "T", UUID.randomUUID(), "XAF", "d").debit(wallet, 10).credit(coll, 9).build());
        assertThrows(IllegalArgumentException.class,
                () -> Posting.builder("X", "T", UUID.randomUUID(), "XAF", "d").debit(wallet, 10).credit(usd, 10).build());
        assertThrows(IllegalArgumentException.class,
                () -> Posting.builder("X", "T", UUID.randomUUID(), "XAF", "d").debit(wallet, 10).build());
    }

    @Test
    void refundsNeverExceedWhatWasCollected() {
        List<RefundSnapshot> refunds = List.of(
                new RefundSnapshot(5_000, RefundStatus.SUCCEEDED),
                new RefundSnapshot(4_000, RefundStatus.PENDING_APPROVAL),
                new RefundSnapshot(6_000, RefundStatus.FAILED),
                new RefundSnapshot(1_000, RefundStatus.REJECTED));
        assertEquals(6_000L, RefundRules.refundable(15_000, refunds));
        assertEquals(PaymentStatus.PARTIALLY_REFUNDED, RefundRules.intentStatus(15_000, refunds));
        assertEquals(PaymentStatus.REFUND_PENDING, RefundRules.intentStatus(15_000,
                List.of(new RefundSnapshot(15_000, RefundStatus.SUBMITTED))));
        assertEquals(PaymentStatus.REFUNDED, RefundRules.intentStatus(15_000,
                List.of(new RefundSnapshot(10_000, RefundStatus.SUCCEEDED), new RefundSnapshot(5_000, RefundStatus.SUCCEEDED))));
        assertEquals(PaymentStatus.SUCCEEDED, RefundRules.intentStatus(15_000,
                List.of(new RefundSnapshot(15_000, RefundStatus.FAILED))));
    }

    @Test
    void refundStatusFollowsTheProviderForward() {
        var completed = new ProviderObservation(State.COMPLETED, "COMPLETED", 5_000L, "XAF", "R1", null, null);
        assertEquals(RefundStatus.SUCCEEDED, RefundRules.afterObservation(RefundStatus.PROCESSING, completed));
        assertNull(RefundRules.afterObservation(RefundStatus.SUCCEEDED, completed));
        assertEquals(RefundStatus.FAILED, RefundRules.afterObservation(RefundStatus.UNKNOWN, ProviderObservation.notFound()));
        assertNull(RefundRules.afterObservation(RefundStatus.SUBMITTED, ProviderObservation.notFound()));
    }

    @Test
    void feesAreRoundedHalfUpInMinorUnits() {
        assertEquals(300L, FeeCalculator.expectedFee(15_000, 200, 0));       // 2 %
        assertEquals(1L, FeeCalculator.expectedFee(25, 200, 0));             // 0.5 -> 1
        assertEquals(350L, FeeCalculator.expectedFee(15_000, 200, 50));
    }
}
