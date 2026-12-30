package com.globalunderscore.gupay.admin;

import com.globalunderscore.gupay.admin.AdminViews.*;
import com.globalunderscore.gupay.audit.AdminAudit;
import com.globalunderscore.gupay.payment.PaymentOrchestrator;
import com.globalunderscore.gupay.payment.PaymentStatus;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.reconciliation.ManualResolutionEntity;
import com.globalunderscore.gupay.reconciliation.ManualResolutionRepository;
import com.globalunderscore.gupay.reconciliation.ManualResolutionService;
import com.globalunderscore.gupay.refund.RefundService;
import com.globalunderscore.gupay.refund.RefundStatus;
import com.globalunderscore.gupay.security.Actors;
import com.globalunderscore.gupay.security.AdminActor;
import com.globalunderscore.gupay.security.Roles;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin: payments (search, detail, provider verification, manual resolution) and refunds. */
@RestController
@RequestMapping("/admin/v1")
public class AdminPaymentController {

    private final AdminQueryService queries;
    private final PaymentOrchestrator orchestrator;
    private final RefundService refunds;
    private final ManualResolutionService resolutions;
    private final ManualResolutionRepository resolutionRepository;
    private final AdminAudit audit;
    private final TransactionTemplate tx;

    public AdminPaymentController(AdminQueryService queries, PaymentOrchestrator orchestrator, RefundService refunds,
                                  ManualResolutionService resolutions, ManualResolutionRepository resolutionRepository,
                                  AdminAudit audit, TransactionTemplate tx) {
        this.queries = queries;
        this.orchestrator = orchestrator;
        this.refunds = refunds;
        this.resolutions = resolutions;
        this.resolutionRepository = resolutionRepository;
        this.audit = audit;
        this.tx = tx;
    }

    @GetMapping("/payments")
    @PreAuthorize(Roles.VIEW)
    @SuppressWarnings("java:S107")
    public AdminViews.Page<AdminViews.PaymentRow> search(@RequestParam(required = false) UUID id,
                                                         @RequestParam(required = false) String externalReference,
                                                         @RequestParam(required = false) String customerReference,
                                                         @RequestParam(required = false) String providerTransactionId,
                                                         @RequestParam(required = false) String phone,
                                                         @RequestParam(required = false) UUID tenantId,
                                                         @RequestParam(required = false) UUID merchantId,
                                                         @RequestParam(required = false) String provider,
                                                         @RequestParam(required = false) PaymentStatus status,
                                                         @RequestParam(required = false) String currency,
                                                         @RequestParam(required = false) Long minAmountMinor,
                                                         @RequestParam(required = false) Long maxAmountMinor,
                                                         @RequestParam(required = false) Instant from,
                                                         @RequestParam(required = false) Instant to,
                                                         @RequestParam(defaultValue = "0") int page,
                                                         @RequestParam(defaultValue = "50") int size,
                                                         HttpServletRequest request) {
        AdminActor actor = Actors.admin(request);
        String digits = phone == null ? null : phone.replaceAll("[^0-9]", "");
        if (digits != null && !(actor.has(Roles.SUPER_ADMIN) || actor.has(Roles.FINANCE))) {
            throw ApiException.forbidden("access_denied", "Searching by phone number needs the FINANCE role");
        }
        if (digits != null) {
            tx.executeWithoutResult(_ -> audit.record(actor, "PHONE_SEARCH", "PAYMENT", "search", null, Map.of()));
        }
        return queries.searchPayments(new AdminQueryService.PaymentFilter(id, externalReference, customerReference,
                        providerTransactionId, digits, tenantId, merchantId, provider, status, currency, minAmountMinor, maxAmountMinor, from, to),
                page, size);
    }

    @GetMapping("/payments/{id}")
    @PreAuthorize(Roles.VIEW)
    public AdminViews.PaymentDetail payment(@PathVariable UUID id, HttpServletRequest request) {
        AdminActor actor = Actors.admin(request);
        return queries.payment(id, actor.has(Roles.SUPER_ADMIN) || actor.has(Roles.FINANCE));
    }

    /** Asks the provider now and applies its answer (never a manual decision). */
    @PostMapping("/payments/{id}/verify")
    @PreAuthorize(Roles.REPLAY)
    public AdminViews.PaymentDetail verify(@PathVariable UUID id, HttpServletRequest request) {
        AdminActor actor = Actors.admin(request);
        UUID attemptId = queries.attemptToVerify(id);
        PaymentOrchestrator.Applied result = orchestrator.checkAndApply(attemptId, actor.ref(), null);
        tx.executeWithoutResult(_ -> audit.record(actor, "PAYMENT_VERIFY", "PAYMENT", id, null, Map.of("result", result.name())));
        return queries.payment(id, actor.has(Roles.SUPER_ADMIN) || actor.has(Roles.FINANCE));
    }

    @PostMapping("/attempts/{attemptId}/manual-resolutions")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public Map<String, UUID> requestResolution(@PathVariable UUID attemptId, @RequestBody AdminViews.ManualResolutionRequest body,
                                               HttpServletRequest request) {
        ManualResolutionEntity.Target target;
        try {
            target = ManualResolutionEntity.Target.valueOf(body.target());
        } catch (RuntimeException e) {
            throw ApiException.unprocessable("invalid_target", "SUCCEEDED or FAILED");
        }
        return Map.of("id", resolutions.request(Actors.admin(request), attemptId, target, body.providerTransactionId(), body.reason(),
                body.evidence()));
    }

    @GetMapping("/manual-resolutions")
    @PreAuthorize(Roles.VIEW)
    public List<AdminViews.ManualResolutionRow> pendingResolutions(@RequestParam(defaultValue = "PENDING") ManualResolutionEntity.Status status) {
        return tx.execute(_ -> resolutionRepository.findByStatusOrderByRequestedAt(status).stream()
                .map(r -> new AdminViews.ManualResolutionRow(r.getId(), r.getAttemptId(), r.getTargetStatus().name(), r.getProviderTransactionId(),
                        r.getReason(), r.getEvidenceReference(), r.getStatus().name(), r.getRequestedBy(), r.getRequestedAt(),
                        r.getDecidedBy(), r.getDecidedAt(), r.getDecisionNote())).toList());
    }

    @PostMapping("/manual-resolutions/{id}/approve")
    @PreAuthorize(Roles.CONFIGURATION)
    public Map<String, String> approveResolution(@PathVariable UUID id, @RequestBody(required = false) AdminViews.Note body,
                                                 HttpServletRequest request) {
        return Map.of("status", resolutions.approve(Actors.admin(request), id, body == null ? null : body.note()).name());
    }

    @PostMapping("/manual-resolutions/{id}/reject")
    @PreAuthorize(Roles.CONFIGURATION)
    public void rejectResolution(@PathVariable UUID id, @RequestBody Note body, HttpServletRequest request) {
        resolutions.reject(Actors.admin(request), id, body.note());
    }

    // ------------------------------------------------------------------------------------------ refunds

    @GetMapping("/refunds")
    @PreAuthorize(Roles.VIEW)
    public AdminViews.Page<AdminViews.RefundRow> refunds(@RequestParam(required = false) RefundStatus status,
                                                         @RequestParam(defaultValue = "0") int page,
                                                         @RequestParam(defaultValue = "50") int size) {
        return queries.refunds(status, page, size);
    }

    @PostMapping("/refunds")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public Map<String, UUID> requestRefund(@RequestBody AdminViews.AdminRefundRequest body, HttpServletRequest request) {
        return Map.of("id", refunds.requestFromAdmin(Actors.admin(request), body.paymentId(), body.amountMinor(), body.reason()));
    }

    @PostMapping("/refunds/{id}/approve")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public void approveRefund(@PathVariable UUID id, HttpServletRequest request) {
        refunds.approve(Actors.admin(request), id);
    }

    @PostMapping("/refunds/{id}/reject")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public void rejectRefund(@PathVariable UUID id, @RequestBody Reason body, HttpServletRequest request) {
        refunds.reject(Actors.admin(request), id, body.reason());
    }

    @PostMapping("/refunds/{id}/manual-completion")
    @PreAuthorize(Roles.FINANCE_ACTION)
    public void completeRefund(@PathVariable UUID id, @RequestBody ManualCompletion body, HttpServletRequest request) {
        refunds.completeManually(Actors.admin(request), id, body.externalReference(), body.evidence());
    }
}
