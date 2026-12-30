package com.globalunderscore.gupay.admin;

import com.globalunderscore.gupay.admin.AdminViews.*;
import com.globalunderscore.gupay.audit.AdminAudit;
import com.globalunderscore.gupay.audit.AdminAuditRepository;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.merchant.ProviderAccountRepository;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.provider.PaymentProvider;
import com.globalunderscore.gupay.provider.ProviderRegistry;
import com.globalunderscore.gupay.reconciliation.*;
import com.globalunderscore.gupay.security.Actors;
import com.globalunderscore.gupay.security.AdminActor;
import com.globalunderscore.gupay.security.Roles;
import com.globalunderscore.gupay.webhook.WebhookAttemptRepository;
import com.globalunderscore.gupay.webhook.WebhookDeliveryEntity;
import com.globalunderscore.gupay.webhook.WebhookDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin: overview, webhook deliveries, reconciliation, statements, settlements, ledger, providers, audit log. */
@RestController
@RequestMapping("/admin/v1")
public class AdminOperationsController {

    private final AdminQueryService queries;
    private final WebhookDispatcher dispatcher;
    private final WebhookAttemptRepository webhookAttempts;
    private final ReconciliationService reconciliation;
    private final ReconciliationRunRepository runs;
    private final ReconciliationExceptionRepository exceptions;
    private final StatementImportService statements;
    private final StatementImportRepository statementImports;
    private final SettlementService settlementService;
    private final SettlementRepository settlements;
    private final WalletBalanceSnapshotRepository wallets;
    private final ProviderAccountRepository accounts;
    private final ProviderRegistry registry;
    private final AdminAuditRepository auditLog;
    private final AdminAudit audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public AdminOperationsController(AdminQueryService queries, WebhookDispatcher dispatcher, WebhookAttemptRepository webhookAttempts,
                                     ReconciliationService reconciliation, ReconciliationRunRepository runs,
                                     ReconciliationExceptionRepository exceptions, StatementImportService statements,
                                     StatementImportRepository statementImports, SettlementService settlementService,
                                     SettlementRepository settlements, WalletBalanceSnapshotRepository wallets,
                                     ProviderAccountRepository accounts, ProviderRegistry registry, AdminAuditRepository auditLog,
                                     AdminAudit audit, TransactionTemplate tx, Clock clock) {
        this.queries = queries;
        this.dispatcher = dispatcher;
        this.webhookAttempts = webhookAttempts;
        this.reconciliation = reconciliation;
        this.runs = runs;
        this.exceptions = exceptions;
        this.statements = statements;
        this.statementImports = statementImports;
        this.settlementService = settlementService;
        this.settlements = settlements;
        this.wallets = wallets;
        this.accounts = accounts;
        this.registry = registry;
        this.auditLog = auditLog;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
    }

    @GetMapping("/overview")
    @PreAuthorize(Roles.VIEW)
    public AdminViews.Overview overview(@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
                                        @RequestParam(required = false) String currency) {
        Instant end = to == null ? clock.instant() : to;
        return queries.overview(from == null ? end.minus(Duration.ofDays(30)) : from, end, currency);
    }

    // ------------------------------------------------------------------------------------------ webhooks

    @GetMapping("/webhook-deliveries")
    @PreAuthorize(Roles.VIEW)
    public AdminViews.Page<AdminViews.DeliveryRow> deliveries(@RequestParam(required = false) WebhookDeliveryEntity.Status status,
                                                              @RequestParam(defaultValue = "0") int page,
                                                              @RequestParam(defaultValue = "50") int size) {
        return queries.deliveries(status, page, size);
    }

    @GetMapping("/webhook-deliveries/{id}/attempts")
    @PreAuthorize(Roles.VIEW)
    public List<Map<String, Object>> deliveryAttempts(@PathVariable UUID id) {
        return tx.execute(_ -> webhookAttempts.findByDeliveryIdOrderById(id).stream().map(a -> {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("attemptNo", a.getAttemptNo());
            m.put("startedAt", a.getStartedAt());
            m.put("durationMs", a.getDurationMs());
            m.put("outcome", a.getOutcome());
            m.put("statusCode", a.getStatusCode());
            m.put("responseExcerpt", a.getResponseExcerpt());
            m.put("error", a.getError());
            m.put("triggeredBy", a.getTriggeredBy());
            m.put("replayReason", a.getReplayReason());
            return m;
        }).toList());
    }

    @PostMapping("/webhook-deliveries/{id}/replay")
    @PreAuthorize(Roles.REPLAY)
    public void replay(@PathVariable UUID id, @RequestBody Reason body, HttpServletRequest request) {
        dispatcher.replay(Actors.admin(request), id, body.reason());
    }

    // ------------------------------------------------------------------------------------------ reconciliation

    @GetMapping("/reconciliation/runs")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public List<AdminViews.RunRow> runs(@RequestParam(defaultValue = "0") int page) {
        return tx.execute(_ -> runs.findAllByOrderByStartedAtDesc(PageRequest.of(page, 50)).getContent().stream()
                .map(r -> new AdminViews.RunRow(r.getId(), r.getProviderAccountId(), r.getBusinessDate(), r.getStatus().name(),
                        r.getCheckedCount(), r.getMatchedCount(), r.getExceptionCount(), r.getStartedAt(), r.getFinishedAt(),
                        r.getTriggeredBy(), r.getError())).toList());
    }

    @PostMapping("/reconciliation/runs")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public Map<String, UUID> run(@RequestBody AdminViews.RunRequest body, HttpServletRequest request) {
        AdminActor actor = Actors.admin(request);
        if (body.businessDate() == null || body.businessDate().isAfter(LocalDate.now(clock))) {
            throw ApiException.unprocessable("invalid_date", "A past or current business date is required");
        }
        tx.executeWithoutResult(_ -> audit.record(actor, "RECONCILIATION_RUN", "PROVIDER_ACCOUNT", body.providerAccountId(), null,
                Map.of("businessDate", body.businessDate().toString())));
        return Map.of("runId", reconciliation.run(body.providerAccountId(), body.businessDate(), actor.ref()));
    }

    @GetMapping("/reconciliation/exceptions")
    @PreAuthorize(Roles.VIEW)
    public AdminViews.Page<AdminViews.ExceptionRow> exceptions(@RequestParam(defaultValue = "OPEN") ReconciliationExceptionEntity.Status status,
                                                               @RequestParam(defaultValue = "0") int page,
                                                               @RequestParam(defaultValue = "50") int size) {
        return queries.exceptions(status, page, size);
    }

    @PostMapping("/reconciliation/exceptions/{id}/resolve")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public void resolve(@PathVariable UUID id, @RequestBody Note body, HttpServletRequest request) {
        close(Actors.admin(request), id, ReconciliationExceptionEntity.Status.RESOLVED, body.note());
    }

    @PostMapping("/reconciliation/exceptions/{id}/dismiss")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public void dismiss(@PathVariable UUID id, @RequestBody Note body, HttpServletRequest request) {
        close(Actors.admin(request), id, ReconciliationExceptionEntity.Status.DISMISSED, body.note());
    }

    private void close(AdminActor actor, UUID id, ReconciliationExceptionEntity.Status outcome, String note) {
        if (note == null || note.isBlank() || note.length() > 500) {
            throw ApiException.unprocessable("note_required", "A note of at most 500 characters is required");
        }
        tx.executeWithoutResult(s -> {
            ReconciliationExceptionEntity e = exceptions.findById(id).orElseThrow(() -> ApiException.notFound("Exception"));
            e.close(outcome, actor.ref(), note, clock.instant());
            audit.record(actor, "EXCEPTION_" + outcome, "RECONCILIATION_EXCEPTION", id, note, Map.of("type", e.getType().name()));
        });
    }

    @PostMapping("/reconciliation/statements")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public StatementImportService.ImportResult importStatement(@RequestBody StatementImportService.ImportRequest body,
                                                               HttpServletRequest request) {
        return statements.importLines(Actors.admin(request), body);
    }

    @GetMapping("/reconciliation/statements")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public List<AdminViews.StatementImportRow> statementImports(@RequestParam(defaultValue = "0") int page) {
        return tx.execute(s -> statementImports.findAllByOrderByImportedAtDesc(PageRequest.of(page, 50)).getContent().stream()
                .map(i -> new AdminViews.StatementImportRow(i.getId(), i.getProviderAccountId(), i.getPeriodStart(), i.getPeriodEnd(),
                        i.getSourceName(), i.getLineCount(), i.getMatchedCount(), i.getExceptionCount(), i.getImportedBy(),
                        i.getImportedAt())).toList());
    }

    // ------------------------------------------------------------------------------------------ settlements, ledger, providers

    @GetMapping("/settlements")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public List<AdminViews.SettlementRow> settlements(@RequestParam(required = false) LocalDate from,
                                                      @RequestParam(required = false) LocalDate to) {
        LocalDate end = to == null ? LocalDate.now(clock) : to;
        return tx.execute(s -> settlements.findBySettlementDateBetweenOrderBySettlementDateDesc(from == null ? end.minusDays(90) : from, end)
                .stream().map(x -> new AdminViews.SettlementRow(x.getId(), x.getProviderAccountId(), x.getProviderSettlementId(),
                        x.getStatus(), x.getSettlementDate(), x.getWalletCurrency(), x.getWalletProvider(), x.getWalletAmountMinor(),
                        x.getAccountCurrency(), x.getSettledAmountMinor(), x.getBankFeeMinor(), x.getDestinationMasked(),
                        x.getPostedEntryId() != null)).toList());
    }

    @PostMapping("/settlements/sync")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public Map<String, Integer> syncSettlements(@RequestBody AdminViews.SyncRequest body, HttpServletRequest request) {
        AdminActor actor = Actors.admin(request);
        ProviderAccountEntity account = tx.execute(s -> accounts.findById(body.providerAccountId())
                .orElseThrow(() -> ApiException.notFound("Provider account")));
        LocalDate to = body.to() == null ? LocalDate.now(clock) : body.to();
        LocalDate from = body.from() == null ? to.minusDays(30) : body.from();
        int opened = settlementService.sync(account, from, to, null);
        tx.executeWithoutResult(s -> audit.record(actor, "SETTLEMENT_SYNC", "PROVIDER_ACCOUNT", account.getId(), null,
                Map.of("from", from.toString(), "to", to.toString())));
        return Map.of("exceptionsOpened", opened);
    }

    @GetMapping("/ledger/accounts")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public List<AdminViews.LedgerAccountRow> ledgerAccounts() {
        return queries.ledgerAccounts();
    }

    @GetMapping("/ledger/entries")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public AdminViews.Page<AdminViews.LedgerEntryRow> ledgerEntries(@RequestParam(required = false) Instant from,
                                                                    @RequestParam(required = false) Instant to,
                                                                    @RequestParam(defaultValue = "0") int page,
                                                                    @RequestParam(defaultValue = "50") int size) {
        Instant end = to == null ? clock.instant() : to;
        return queries.ledgerEntries(from == null ? end.minus(Duration.ofDays(30)) : from, end, page, size);
    }

    /** What the provider currently enables for this account (from its live configuration). */
    @GetMapping("/provider-accounts/{id}/methods")
    @PreAuthorize(Roles.VIEW)
    public List<AdminViews.MethodRow> methods(@PathVariable UUID id, @RequestParam String country, @RequestParam String currency) {
        ProviderAccountEntity account = tx.execute(s -> accounts.findById(id).orElseThrow(() -> ApiException.notFound("Provider account")));
        PaymentProvider provider = registry.get(account.getProvider());
        return provider.collectionMethods(account, country, currency).stream().map(m -> new AdminViews.MethodRow(m.providerMethod(),
                m.displayName(), m.availability().name(), m.minMinor(), m.maxMinor(), m.decimals())).toList();
    }

    @GetMapping("/provider-accounts/{id}/wallet-snapshots")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public List<AdminViews.WalletRow> walletSnapshots(@PathVariable UUID id) {
        return tx.execute(s -> wallets.findTop20ByProviderAccountIdOrderByTakenAtDesc(id).stream()
                .map(w -> new AdminViews.WalletRow(w.getCountry(), w.getCurrency(), w.getWalletProvider(), w.getProviderBalanceMinor(),
                        w.getLedgerBalanceMinor(), w.getTakenAt())).toList());
    }

    @GetMapping("/audit-log")
    @PreAuthorize(Roles.AUDIT_LOG)
    public AdminViews.Page<AdminViews.AuditRow> auditLog(@RequestParam(required = false) Instant from,
                                                         @RequestParam(required = false) Instant to,
                                                         @RequestParam(required = false) String targetType,
                                                         @RequestParam(required = false) String targetId,
                                                         @RequestParam(defaultValue = "0") int page,
                                                         @RequestParam(defaultValue = "50") int size) {
        return tx.execute(s -> {
            var pageable = PageRequest.of(page, Math.min(size, 200));
            Instant end = to == null ? clock.instant() : to;
            var result = targetType != null && targetId != null ? auditLog.findByTargetTypeAndTargetIdOrderByIdDesc(targetType, targetId, pageable)
                    : auditLog.findByOccurredAtBetweenOrderByIdDesc(from == null ? end.minus(Duration.ofDays(30)) : from, end, pageable);
            return new AdminViews.Page<>(result.getContent().stream().map(a -> new AdminViews.AuditRow(a.getId(), a.getActorSubject(),
                    a.getActorName(), a.getActorRoles(), a.getAction(), a.getTargetType(), a.getTargetId(), a.getReason(), a.getDetails(),
                    a.getClientIp(), a.getOccurredAt())).toList(), page, size, result.getTotalElements());
        });
    }
}
