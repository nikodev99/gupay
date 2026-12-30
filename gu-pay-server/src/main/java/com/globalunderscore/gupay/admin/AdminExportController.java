package com.globalunderscore.gupay.admin;

import com.globalunderscore.gupay.admin.ExportService.*;
import com.globalunderscore.gupay.admin.AdminViews.*;
import com.globalunderscore.gupay.audit.AdminAudit;
import com.globalunderscore.gupay.payment.PaymentStatus;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.reconciliation.ReconciliationExceptionEntity;
import com.globalunderscore.gupay.refund.RefundStatus;
import com.globalunderscore.gupay.security.Actors;
import com.globalunderscore.gupay.security.AdminActor;
import com.globalunderscore.gupay.security.Roles;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin exports for accounting: payments, refunds, exceptions; CSV or XLSX; at most 100 000 rows; audited. */
@RestController
@RequestMapping("/admin/v1/exports")
public class AdminExportController {

    private static final int MAX_ROWS = 100_000;

    private final AdminQueryService queries;
    private final ExportService exports;
    private final AdminAudit audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AdminExportController(AdminQueryService queries, ExportService exports, AdminAudit audit, TransactionTemplate tx, Clock clock) {
        this.queries = queries;
        this.exports = exports;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
    }

    @GetMapping("/payments.{format}")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public ResponseEntity<byte[]> payments(@PathVariable String format, @RequestParam(required = false) Instant from,
                                           @RequestParam(required = false) Instant to, @RequestParam(required = false) PaymentStatus status,
                                           @RequestParam(required = false) UUID tenantId, @RequestParam(required = false) UUID merchantId,
                                           @RequestParam(required = false) String currency, HttpServletRequest request) {
        List<AdminViews.PaymentRow> rows = queries.exportPayments(new AdminQueryService.PaymentFilter(null, null, null, null, null, tenantId,
                merchantId, null, status, currency, null, null, from, to), MAX_ROWS);
        ExportService.Table<AdminViews.PaymentRow> table = new ExportService.Table<>("Paiements", List.of(
                new ExportService.Column<>("Id GU Pay", Type.TEXT, PaymentRow::id),
                new Column<>("Application", Type.TEXT, PaymentRow::tenant),
                new Column<>("Marchand", Type.TEXT, PaymentRow::merchant),
                new Column<>("Objet", Type.TEXT, PaymentRow::purpose),
                new Column<>("Référence", Type.TEXT, PaymentRow::externalReference),
                new Column<>("Statut", Type.TEXT, PaymentRow::status),
                new Column<>("Montant", Type.AMOUNT, PaymentRow::amountMinor),
                new Column<>("Remboursé", Type.AMOUNT, PaymentRow::refundedMinor),
                new Column<>("Devise", Type.TEXT, PaymentRow::currency),
                new Column<>("Client", Type.TEXT, PaymentRow::customerReference),
                new Column<>("Opérateur", Type.TEXT, PaymentRow::providerMethod),
                new Column<>("Réf. opérateur", Type.TEXT, PaymentRow::providerTransactionId),
                new Column<>("Créé le", Type.INSTANT, PaymentRow::createdAt),
                new Column<>("Payé le", Type.INSTANT, PaymentRow::succeededAt)), rows, PaymentRow::currency);
        return send(request, "payments", format, table, rows.size());
    }

    @GetMapping("/refunds.{format}")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public ResponseEntity<byte[]> refunds(@PathVariable String format, @RequestParam(required = false) RefundStatus status,
                                          HttpServletRequest request) {
        List<RefundRow> rows = queries.refundsForExport(status, MAX_ROWS);
        Table<RefundRow> table = new Table<>("Remboursements", List.of(
                new Column<>("Id", Type.TEXT, RefundRow::id),
                new Column<>("Paiement", Type.TEXT, RefundRow::paymentId),
                new Column<>("Référence", Type.TEXT, RefundRow::externalReference),
                new Column<>("Statut", Type.TEXT, RefundRow::status),
                new Column<>("Montant", Type.AMOUNT, RefundRow::amountMinor),
                new Column<>("Devise", Type.TEXT, RefundRow::currency),
                new Column<>("Motif", Type.TEXT, RefundRow::reason),
                new Column<>("Demandé par", Type.TEXT, RefundRow::requestedBy),
                new Column<>("Approuvé par", Type.TEXT, RefundRow::approvedBy),
                new Column<>("Manuel", Type.TEXT, r -> r.manual() ? "Oui" : "Non"),
                new Column<>("Créé le", Type.INSTANT, RefundRow::createdAt),
                new Column<>("Terminé le", Type.INSTANT, RefundRow::finalisedAt)), rows, RefundRow::currency);
        return send(request, "refunds", format, table, rows.size());
    }

    @GetMapping("/exceptions.{format}")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public ResponseEntity<byte[]> exceptions(@PathVariable String format,
                                             @RequestParam(defaultValue = "OPEN") ReconciliationExceptionEntity.Status status,
                                             HttpServletRequest request) {
        List<ExceptionRow> rows = queries.exceptionsForExport(status, MAX_ROWS);
        Table<ExceptionRow> table = new Table<>("Anomalies", List.of(
                new Column<>("Id", Type.TEXT, ExceptionRow::id),
                new Column<>("Type", Type.TEXT, ExceptionRow::type),
                new Column<>("Gravité", Type.TEXT, ExceptionRow::severity),
                new Column<>("Statut", Type.TEXT, ExceptionRow::status),
                new Column<>("Paiement", Type.TEXT, ExceptionRow::paymentId),
                new Column<>("Réf. opérateur", Type.TEXT, ExceptionRow::providerReference),
                new Column<>("Attendu", Type.AMOUNT, ExceptionRow::expectedMinor),
                new Column<>("Constaté", Type.AMOUNT, ExceptionRow::actualMinor),
                new Column<>("Devise", Type.TEXT, ExceptionRow::currency),
                new Column<>("Détail", Type.TEXT, ExceptionRow::detail),
                new Column<>("Détecté le", Type.INSTANT, ExceptionRow::detectedAt),
                new Column<>("Clôturé par", Type.TEXT, ExceptionRow::resolvedBy),
                new Column<>("Note", Type.TEXT, ExceptionRow::resolutionNote)), rows,
                r -> r.currency() == null ? "XAF" : r.currency());
        return send(request, "exceptions", format, table, rows.size());
    }

    private <T> ResponseEntity<byte[]> send(HttpServletRequest request, String dataset, String format, Table<T> table, int count) {
        AdminActor actor = Actors.admin(request);
        byte[] body;
        MediaType type;
        if ("csv".equals(format)) {
            body = exports.csv(table);
            type = new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8);
        } else if ("xlsx".equals(format)) {
            body = exports.xlsx(table);
            type = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        } else {
            throw ApiException.badRequest("invalid_format", "csv or xlsx");
        }
        tx.executeWithoutResult(_ -> audit.record(actor, "EXPORT", "EXPORT", dataset, null, Map.of("format", format, "rows", count)));
        String name = "gu-pay-" + dataset + "-" + LocalDate.now(clock) + "." + format;
        return ResponseEntity.ok().contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(body);
    }
}
