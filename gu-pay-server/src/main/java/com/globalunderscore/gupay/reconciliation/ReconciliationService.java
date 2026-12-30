package com.globalunderscore.gupay.reconciliation;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.ledger.LedgerService;
import com.globalunderscore.gupay.ledger.Posting;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.merchant.ProviderAccountRepository;
import com.globalunderscore.gupay.payment.PaymentAttemptEntity;
import com.globalunderscore.gupay.payment.PaymentAttemptRepository;
import com.globalunderscore.gupay.payment.PaymentOrchestrator;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.provider.PaymentProvider;
import com.globalunderscore.gupay.provider.ProviderObservation;
import com.globalunderscore.gupay.provider.ProviderRegistry;
import com.globalunderscore.gupay.refund.RefundEntity;
import com.globalunderscore.gupay.refund.RefundOrchestrator;
import com.globalunderscore.gupay.refund.RefundRepository;
import org.jobrunr.jobs.annotations.Job;
import org.jobrunr.jobs.annotations.Recurring;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Daily reconciliation of one provider account for one business day (Africa/Brazzaville):
 * <ol>
 *   <li>every attempt and refund created or finalised that day is checked again with the provider and compared
 *       (status, amount, currency) — differences become exceptions, open statuses are moved forward;</li>
 *   <li>settlements of the last days are synchronised and posted (SettlementService);</li>
 *   <li>collections past their expected settlement date without settlement are reported;</li>
 *   <li>provider wallet balances are compared with the ledger's PROVIDER_WALLET accounts.</li>
 * </ol>
 * Provider statements (fees, unknown transactions) are imported separately (StatementImportService).
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final ReconciliationRunRepository runs;
    private final ProviderAccountRepository accounts;
    private final PaymentAttemptRepository attempts;
    private final RefundRepository refunds;
    private final PaymentOrchestrator payments;
    private final RefundOrchestrator refundOrchestrator;
    private final SettlementService settlements;
    private final PaymentSettlementViewRepository settlementView;
    private final WalletBalanceSnapshotRepository snapshots;
    private final LedgerService ledger;
    private final ProviderRegistry registry;
    private final ExceptionRecorder exceptions;
    private final TransactionTemplate tx;
    private final GuPayProperties props;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public ReconciliationService(ReconciliationRunRepository runs, ProviderAccountRepository accounts,
                                 PaymentAttemptRepository attempts, RefundRepository refunds, PaymentOrchestrator payments,
                                 RefundOrchestrator refundOrchestrator, SettlementService settlements,
                                 PaymentSettlementViewRepository settlementView, WalletBalanceSnapshotRepository snapshots,
                                 LedgerService ledger, ProviderRegistry registry, ExceptionRecorder exceptions,
                                 TransactionTemplate tx, GuPayProperties props, Clock clock) {
        this.runs = runs;
        this.accounts = accounts;
        this.attempts = attempts;
        this.refunds = refunds;
        this.payments = payments;
        this.refundOrchestrator = refundOrchestrator;
        this.settlements = settlements;
        this.settlementView = settlementView;
        this.snapshots = snapshots;
        this.ledger = ledger;
        this.registry = registry;
        this.exceptions = exceptions;
        this.tx = tx;
        this.props = props;
        this.clock = clock;
    }

    /** Every night at 02:30 (business zone): the previous day, for every usable provider account. */
    @Recurring(id = "daily-reconciliation", cron = "30 2 * * *", zoneId = "Africa/Brazzaville")
    @Job(name = "Daily reconciliation")
    public void nightly() {
        LocalDate yesterday = LocalDate.now(clock.withZone(zone())).minusDays(1);
        for (ProviderAccountEntity account : accounts.findAll()) {
            if (registry.usable(account)) {
                run(account.getId(), yesterday, "system");
            }
        }
    }

    public UUID run(UUID providerAccountId, LocalDate day, String triggeredBy) {
        ProviderAccountEntity account = accounts.findById(providerAccountId).orElseThrow(() -> ApiException.notFound("Provider account"));
        if (!registry.usable(account)) {
            throw ApiException.unprocessable("account_not_usable", "This provider account is not usable in this environment");
        }
        UUID runId;
        try {
            runId = tx.execute(s -> runs.saveAndFlush(new ReconciliationRunEntity(Ids.next(), providerAccountId, day, triggeredBy,
                    clock.instant())).getId());
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("run_in_progress", "A reconciliation of this account is already running");
        }
        try {
            int[] counts = execute(account, day, runId);
            tx.executeWithoutResult(s -> runs.findById(runId).orElseThrow().finish(counts[0], counts[1], counts[2], clock.instant()));
        } catch (RuntimeException e) {
            log.error("reconciliation {} failed", runId, e);
            tx.executeWithoutResult(s -> runs.findById(runId).orElseThrow().fail(e.getClass().getSimpleName() + ": " + e.getMessage(),
                    clock.instant()));
        }
        return runId;
    }

    /** @return checked, matched (no change, no exception), exceptions */
    private int[] execute(ProviderAccountEntity account, LocalDate day, UUID runId) {
        Instant from = day.atStartOfDay(zone()).toInstant();
        Instant to = day.plusDays(1).atStartOfDay(zone()).toInstant();
        PaymentProvider provider = registry.get(account.getProvider());
        int checked = 0;
        int matched = 0;
        int problems = 0;
        for (PaymentAttemptEntity attempt : attempts.findForReconciliation(account.getId(), from, to)) {
            ProviderObservation seen;
            try {
                seen = provider.collectionStatus(account, attempt.getProviderRequestId());
            } catch (PaymentProvider.ProviderUnavailableException e) {
                throw new IllegalStateException("provider unavailable during reconciliation", e);
            }
            checked++;
            switch (payments.apply(attempt.getId(), seen, "reconciliation", runId)) {
                case UNCHANGED -> matched++;
                case EXCEPTION -> problems++;
                default -> { }
            }
        }
        for (RefundEntity refund : refunds.findForReconciliation(account.getId(), from, to)) {
            try {
                refundOrchestrator.apply(refund.getId(), provider.refundStatus(account, refund.getProviderRequestId()),
                        "reconciliation", runId);
                checked++;
            } catch (PaymentProvider.ProviderUnavailableException e) {
                throw new IllegalStateException("provider unavailable during reconciliation", e);
            }
        }
        problems += settlements.sync(account, day.minusDays(7), day, runId);
        problems += unsettled(runId);
        problems += wallets(account, provider, runId);
        return new int[]{checked, matched, problems};
    }

    private int unsettled(UUID runId) {
        LocalDate limit = LocalDate.now(clock.withZone(zone())).minusDays(props.reconciliation().settlementGraceDays());
        Integer opened = tx.execute(s -> {
            int n = 0;
            for (PaymentSettlementView v : settlementView.findUnsettledExpectedBefore(limit)) {
                if (exceptions.raise(ExceptionType.SUCCESS_WITHOUT_SETTLEMENT, "intent:" + v.getIntentId(), v.getProviderAccountId(),
                        new ExceptionRecorder.Refs(v.getIntentId(), null, null, v.getCurrency(), runId), null, v.getNetMinor(), null,
                        "collected on " + v.getSucceededAt() + ", settlement expected by " + v.getExpectedSettlementDate())) {
                    n++;
                }
            }
            return n;
        });
        return opened == null ? 0 : opened;
    }

    private int wallets(ProviderAccountEntity account, PaymentProvider provider, UUID runId) {
        List<PaymentProvider.WalletBalance> balances;
        try {
            balances = provider.walletBalances(account);
        } catch (PaymentProvider.ProviderUnavailableException e) {
            return 0;
        }
        Integer opened = tx.execute(s -> {
            int n = 0;
            for (PaymentProvider.WalletBalance b : balances) {
                long book = ledger.balance(account.getMerchantId(), account.getId(), Posting.AccountType.PROVIDER_WALLET, b.currency());
                snapshots.save(new WalletBalanceSnapshotEntity(account.getId(), b.country(), b.currency(), b.providerMethod(),
                        b.balanceMinor(), book, clock.instant()));
                if (book != b.balanceMinor() && exceptions.raise(ExceptionType.WALLET_BALANCE_MISMATCH,
                        "wallet:" + account.getId() + ":" + b.currency() + ":" + b.providerMethod() + ":" + LocalDate.now(clock.withZone(zone())),
                        account.getId(), new ExceptionRecorder.Refs(null, null, null, b.currency(), runId), b.providerMethod(), book, b.balanceMinor(),
                        "ledger wallet " + book + " vs provider " + b.balanceMinor()
                                + " (unimported fees or operations outside GU Pay explain a difference)")) {
                    n++;
                }
            }
            return n;
        });
        return opened == null ? 0 : opened;
    }

    private ZoneId zone() {
        return ZoneId.of(props.reconciliation().zone());
    }
}
