package com.globalunderscore.gupay.reconciliation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Matches provider statement lines (GU Pay's normalised format) with GU Pay's own records. Pure logic.
 * PawaPay's statement CSV columns are not documented publicly yet, so lines arrive normalised through the admin API;
 * a CSV mapper can feed the same matcher once the format is confirmed.
 */
public final class StatementMatcher {

    public enum Operation { COLLECTION, REFUND, PAYOUT, FEE, SETTLEMENT, ADJUSTMENT, OTHER }

    public enum MatchStatus { MATCHED, UNMATCHED, DUPLICATE, MISMATCH, IGNORED }

    public record Line(int lineNo, Operation operation, UUID providerRequestId, String providerTransactionId, long amountMinor,
                       long feeMinor, String currency, Instant occurredAt) {

        String key() {
            return operation + ":" + (providerRequestId != null ? providerRequestId.toString() : providerTransactionId);
        }
    }

    /** A GU Pay attempt or refund found for a line. */
    public record Known(UUID id, boolean refund, long amountMinor, String currency, boolean succeeded, Long expectedFeeMinor) {
    }

    public interface Lookup {
        Optional<Known> attempt(UUID providerRequestId, String providerTransactionId);

        Optional<Known> refund(UUID providerRequestId, String providerTransactionId);

        /** The same operation for the same transaction was in an earlier import. */
        boolean importedBefore(String key);
    }

    public record Finding(ExceptionType type, String detail, Long expectedMinor, Long actualMinor) {
    }

    public record Outcome(Line line, MatchStatus status, Known known, List<Finding> findings) {
    }

    private StatementMatcher() {
    }

    public static List<Outcome> match(List<Line> lines, Lookup lookup) {
        List<Outcome> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Line line : lines) {
            out.add(matchOne(line, lookup, seen));
        }
        return out;
    }

    private static Outcome matchOne(Line line, Lookup lookup, Set<String> seen) {
        List<Finding> findings = new ArrayList<>();
        switch (line.operation()) {
            case FEE, SETTLEMENT, OTHER -> {
                return new Outcome(line, MatchStatus.IGNORED, null, findings);
            }
            case PAYOUT, ADJUSTMENT -> {
                findings.add(new Finding(ExceptionType.MISSING_IN_GU_PAY,
                        line.operation() + " in the provider statement without a GU Pay operation", null, line.amountMinor()));
                return new Outcome(line, MatchStatus.UNMATCHED, null, findings);
            }
            default -> {
                // COLLECTION, REFUND below
            }
        }
        if (line.providerRequestId() == null && line.providerTransactionId() == null) {
            findings.add(new Finding(ExceptionType.MISSING_IN_GU_PAY, "statement line without any reference", null, line.amountMinor()));
            return new Outcome(line, MatchStatus.UNMATCHED, null, findings);
        }
        if (!seen.add(line.key()) || lookup.importedBefore(line.key())) {
            findings.add(new Finding(ExceptionType.DUPLICATE_TRANSACTION, "the same " + line.operation()
                    + " appears more than once in provider statements", null, line.amountMinor()));
            return new Outcome(line, MatchStatus.DUPLICATE, null, findings);
        }
        boolean refund = line.operation() == Operation.REFUND;
        Optional<Known> found = refund ? lookup.refund(line.providerRequestId(), line.providerTransactionId())
                : lookup.attempt(line.providerRequestId(), line.providerTransactionId());
        if (found.isEmpty()) {
            findings.add(new Finding(ExceptionType.MISSING_IN_GU_PAY,
                    "the provider moved money for a transaction GU Pay does not know", null, line.amountMinor()));
            return new Outcome(line, MatchStatus.UNMATCHED, null, findings);
        }
        Known known = found.get();
        MatchStatus status = MatchStatus.MATCHED;
        if (!known.succeeded()) {
            findings.add(new Finding(refund ? ExceptionType.REFUND_STATUS_MISMATCH : ExceptionType.STATUS_MISMATCH,
                    "the statement shows a completed transaction that GU Pay does not record as succeeded", null, line.amountMinor()));
            status = MatchStatus.MISMATCH;
        }
        if (!known.currency().equals(line.currency())) {
            findings.add(new Finding(ExceptionType.CURRENCY_MISMATCH, "statement currency " + line.currency(), null, null));
            status = MatchStatus.MISMATCH;
        } else if (Math.abs(line.amountMinor()) != known.amountMinor()) {
            findings.add(new Finding(ExceptionType.AMOUNT_MISMATCH, "statement amount differs", known.amountMinor(),
                    Math.abs(line.amountMinor())));
            status = MatchStatus.MISMATCH;
        }
        if (known.expectedFeeMinor() != null && line.feeMinor() != known.expectedFeeMinor()) {
            findings.add(new Finding(ExceptionType.UNEXPECTED_FEE, "fee differs from the configured fee rule",
                    known.expectedFeeMinor(), line.feeMinor()));
        }
        return new Outcome(line, status, known, findings);
    }
}
