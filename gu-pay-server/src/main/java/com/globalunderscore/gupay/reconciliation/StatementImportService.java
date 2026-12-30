package com.globalunderscore.gupay.reconciliation;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.globalunderscore.gupay.audit.AdminAudit;
import com.globalunderscore.gupay.ledger.LedgerService;
import com.globalunderscore.gupay.ledger.Postings;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.merchant.ProviderAccountRepository;
import com.globalunderscore.gupay.payment.*;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.platform.crypto.Digests;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.platform.money.CurrencyRules;
import com.globalunderscore.gupay.refund.RefundEntity;
import com.globalunderscore.gupay.refund.RefundRepository;
import com.globalunderscore.gupay.refund.RefundStatus;
import com.globalunderscore.gupay.security.AdminActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Imports provider statement lines in GU Pay's normalised format, matches them (StatementMatcher), opens exceptions,
 * and posts the actual provider fees of matched collections. The same content cannot be imported twice.
 */
@Service
public class StatementImportService {

    public record ImportLine(String operation, UUID providerRequestId, String providerTransactionId, String amount, String fee,
                             String currency, Instant occurredAt) {
    }

    public record ImportRequest(UUID providerAccountId, LocalDate periodStart, LocalDate periodEnd, String sourceName,
                                List<ImportLine> lines) {
    }

    public record ImportResult(UUID importId, int lines, int matched, int exceptions) {
    }

    private final StatementImportRepository imports;
    private final StatementLineRepository lines;
    private final ProviderAccountRepository accounts;
    private final PaymentAttemptRepository attempts;
    private final PaymentIntentRepository intents;
    private final RefundRepository refunds;
    private final LedgerService ledger;
    private final ExceptionRecorder exceptions;
    private final AdminAudit audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public StatementImportService(StatementImportRepository imports, StatementLineRepository lines, ProviderAccountRepository accounts,
                                  PaymentAttemptRepository attempts, PaymentIntentRepository intents, RefundRepository refunds,
                                  LedgerService ledger, ExceptionRecorder exceptions, AdminAudit audit, TransactionTemplate tx,
                                  Clock clock) {
        this.imports = imports;
        this.lines = lines;
        this.accounts = accounts;
        this.attempts = attempts;
        this.intents = intents;
        this.refunds = refunds;
        this.ledger = ledger;
        this.exceptions = exceptions;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
    }

    public ImportResult importLines(AdminActor actor, ImportRequest request) {
        if (request.lines() == null || request.lines().isEmpty() || request.lines().size() > 50_000) {
            throw ApiException.unprocessable("invalid_statement", "Between 1 and 50 000 lines are expected");
        }
        if (request.periodStart() == null || request.periodEnd() == null || request.periodEnd().isBefore(request.periodStart())) {
            throw ApiException.unprocessable("invalid_period", "periodStart and periodEnd are required, in order");
        }
        List<StatementMatcher.Line> parsed = parse(request.lines());
        String sha = Digests.sha256Hex(parsed.stream().map(StatementMatcher.Line::toString).collect(Collectors.joining("\n"))
                .getBytes(StandardCharsets.UTF_8));
        return tx.execute(_ -> {
            ProviderAccountEntity account = accounts.findById(request.providerAccountId())
                    .orElseThrow(() -> ApiException.notFound("Provider account"));
            if (imports.existsByProviderAccountIdAndContentSha256(account.getId(), sha)) {
                throw ApiException.conflict("statement_already_imported", "This statement was already imported");
            }
            UUID importId = Ids.next();
            List<StatementMatcher.Outcome> outcomes = StatementMatcher.match(parsed, lookup());
            int matched = 0;
            int opened = 0;
            for (StatementMatcher.Outcome o : outcomes) {
                StatementLineEntity row = lines.save(new StatementLineEntity(importId, o));
                if (o.status() == StatementMatcher.MatchStatus.MATCHED) {
                    matched++;
                }
                for (StatementMatcher.Finding f : o.findings()) {
                    String ref = o.line().providerRequestId() != null ? o.line().providerRequestId().toString() : o.line().providerTransactionId();
                    ExceptionRecorder.Refs refs = o.known() == null ? new ExceptionRecorder.Refs(null, null, null, o.line().currency(), null)
                            : o.known().refund() ? new ExceptionRecorder.Refs(null, null, o.known().id(), o.line().currency(), null)
                            : new ExceptionRecorder.Refs(intentOf(o.known().id()), o.known().id(), null, o.line().currency(), null);
                    if (exceptions.raise(f.type(), "statement:" + o.line().operation() + ":" + ref, account.getId(), refs, ref,
                            f.expectedMinor(), f.actualMinor(), f.detail() + " (statement line " + o.line().lineNo() + ")")) {
                        opened++;
                    }
                }
                postFee(account, o, row, importId);
            }
            imports.save(new StatementImportEntity(importId, account.getId(), request.periodStart(), request.periodEnd(),
                    request.sourceName() == null ? "upload" : request.sourceName(), sha, outcomes.size(), matched, opened,
                    actor.ref(), clock.instant()));
            audit.record(actor, "STATEMENT_IMPORT", "STATEMENT_IMPORT", importId, null,
                    Map.of("lines", outcomes.size(), "matched", matched, "exceptions", opened));
            return new ImportResult(importId, outcomes.size(), matched, opened);
        });
    }

    private void postFee(ProviderAccountEntity account, StatementMatcher.Outcome o, StatementLineEntity row, UUID importId) {
        if (o.known() == null || o.known().refund() || o.line().feeMinor() <= 0 || o.status() == StatementMatcher.MatchStatus.DUPLICATE) {
            return;
        }
        UUID sourceId = UUID.nameUUIDFromBytes((importId + ":" + row.getLineNo()).getBytes(StandardCharsets.UTF_8));
        PaymentAttemptEntity attempt = attempts.findById(o.known().id()).orElseThrow();
        PaymentIntentEntity intent = intents.lockById(attempt.getIntentId()).orElseThrow();
        ledger.post(Postings.providerFee(sourceId, account.getMerchantId(), account.getId(), o.line().currency(), o.line().feeMinor(),
                intent.getExternalReference()), "statement");
        intent.setActualFee((intent.getActualFeeMinor() == null ? 0 : intent.getActualFeeMinor()) + o.line().feeMinor(), clock.instant());
    }

    private StatementMatcher.Lookup lookup() {
        return new StatementMatcher.Lookup() {
            @Override
            public Optional<StatementMatcher.Known> attempt(UUID requestId, String txId) {
                Optional<PaymentAttemptEntity> a = requestId != null ? attempts.findByProviderRequestId(requestId)
                        : attempts.findByProviderTransactionId(txId).stream().findFirst();
                return a.map(x -> {
                    PaymentIntentEntity intent = intents.findById(x.getIntentId()).orElseThrow();
                    return new StatementMatcher.Known(x.getId(), false, x.getAmountMinor(), x.getCurrency(), x.getStatus() == AttemptStatus.SUCCEEDED,
                            intent.getExpectedFeeMinor());
                });
            }

            @Override
            public Optional<StatementMatcher.Known> refund(UUID requestId, String txId) {
                Optional<RefundEntity> r = requestId != null ? refunds.findByProviderRequestId(requestId)
                        : refunds.findByProviderTransactionId(txId).stream().findFirst();
                return r.map(x -> new StatementMatcher.Known(x.getId(), true, x.getAmountMinor(), x.getCurrency(),
                        x.getStatus() == RefundStatus.SUCCEEDED, null));
            }

            @Override
            public boolean importedBefore(String key) {
                int colon = key.indexOf(':');
                String operation = key.substring(0, colon);
                String ref = key.substring(colon + 1);
                UUID requestId = null;
                try {
                    requestId = UUID.fromString(ref);
                } catch (IllegalArgumentException e) {
                    // a provider transaction id
                }
                return requestId != null
                        ? lines.existsByOperationAndProviderRequestIdAndMatchStatusNot(operation, requestId, "DUPLICATE")
                        : lines.existsByOperationAndProviderTransactionIdAndMatchStatusNot(operation, ref, "DUPLICATE");
            }
        };
    }

    private UUID intentOf(UUID attemptId) {
        return attempts.findIntentId(attemptId).orElse(null);
    }

    private static List<StatementMatcher.Line> parse(List<ImportLine> input) {
        ApiException.Validation v = new ApiException.Validation();
        List<StatementMatcher.Line> out = new java.util.ArrayList<>();
        int no = 0;
        for (ImportLine l : input) {
            no++;
            String field = "lines[" + no + "]";
            try {
                StatementMatcher.Operation op = StatementMatcher.Operation.valueOf(l.operation());
                long amount = CurrencyRules.fromDecimalString(l.amount(), l.currency());
                long fee = l.fee() == null || l.fee().isBlank() ? 0 : CurrencyRules.fromDecimalString(l.fee(), l.currency());
                v.require(fee >= 0, field + ".fee", "invalid", "Fees are positive");
                v.require(l.occurredAt() != null, field + ".occurredAt", "required", "Date and time of the operation");
                out.add(new StatementMatcher.Line(no, op, l.providerRequestId(), l.providerTransactionId(), amount, Math.max(fee, 0), l.currency(),
                        l.occurredAt() == null ? Instant.EPOCH : l.occurredAt()));
            } catch (RuntimeException e) {
                v.require(false, field, "invalid", "operation, amount (decimal) and currency (ISO 4217) are required");
            }
        }
        v.throwIfAny();
        return out;
    }
}
