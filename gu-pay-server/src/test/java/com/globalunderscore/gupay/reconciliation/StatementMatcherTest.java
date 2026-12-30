package com.globalunderscore.gupay.reconciliation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.globalunderscore.gupay.reconciliation.StatementMatcher.Known;
import com.globalunderscore.gupay.reconciliation.StatementMatcher.Line;
import com.globalunderscore.gupay.reconciliation.StatementMatcher.MatchStatus;
import com.globalunderscore.gupay.reconciliation.StatementMatcher.Operation;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StatementMatcherTest {

    private final UUID paid = UUID.randomUUID();
    private final UUID failed = UUID.randomUUID();
    private final Instant at = Instant.parse("2026-12-22T09:00:00Z");

    private final StatementMatcher.Lookup lookup = new StatementMatcher.Lookup() {
        private final Map<UUID, Known> attempts = Map.of(
                paid, new Known(UUID.randomUUID(), false, 15_000, "XAF", true, 300L),
                failed, new Known(UUID.randomUUID(), false, 15_000, "XAF", false, null));

        @Override
        public Optional<Known> attempt(UUID requestId, String txId) {
            return Optional.ofNullable(requestId == null ? null : attempts.get(requestId));
        }

        @Override
        public Optional<Known> refund(UUID requestId, String txId) {
            return Optional.empty();
        }

        @Override
        public boolean importedBefore(String key) {
            return false;
        }
    };

    private Line line(int no, Operation op, UUID request, long amount, long fee) {
        return new Line(no, op, request, null, amount, fee, "XAF", at);
    }

    @Test
    void classifiesEveryLine() {
        var out = StatementMatcher.match(List.of(
                line(1, Operation.COLLECTION, paid, 15_000, 300),
                line(2, Operation.COLLECTION, paid, 15_000, 300),
                line(3, Operation.COLLECTION, failed, 15_000, 300),
                line(4, Operation.COLLECTION, UUID.randomUUID(), 9_000, 0),
                line(5, Operation.SETTLEMENT, null, -100_000, 0),
                line(6, Operation.PAYOUT, UUID.randomUUID(), -5_000, 0)), lookup);
        assertEquals(MatchStatus.MATCHED, out.get(0).status());
        assertTrue(out.get(0).findings().isEmpty());
        assertEquals(MatchStatus.DUPLICATE, out.get(1).status());
        assertEquals(ExceptionType.DUPLICATE_TRANSACTION, out.get(1).findings().get(0).type());
        assertEquals(MatchStatus.MISMATCH, out.get(2).status());
        assertEquals(ExceptionType.STATUS_MISMATCH, out.get(2).findings().get(0).type());
        assertEquals(MatchStatus.UNMATCHED, out.get(3).status());
        assertEquals(ExceptionType.MISSING_IN_GU_PAY, out.get(3).findings().get(0).type());
        assertEquals(MatchStatus.IGNORED, out.get(4).status());
        assertEquals(ExceptionType.MISSING_IN_GU_PAY, out.get(5).findings().get(0).type());
    }

    @Test
    void flagsAmountsAndFeesThatDiffer() {
        var out = StatementMatcher.match(List.of(line(1, Operation.COLLECTION, paid, 14_000, 450)), lookup);
        assertEquals(MatchStatus.MISMATCH, out.get(0).status());
        var types = out.get(0).findings().stream().map(StatementMatcher.Finding::type).toList();
        assertEquals(List.of(ExceptionType.AMOUNT_MISMATCH, ExceptionType.UNEXPECTED_FEE), types);
    }
}
