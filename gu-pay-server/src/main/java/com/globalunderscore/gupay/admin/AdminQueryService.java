package com.globalunderscore.gupay.admin;

import com.globalunderscore.gupay.admin.AdminViews.*;
import com.globalunderscore.gupay.ledger.*;
import com.globalunderscore.gupay.ledger.Posting.*;
import com.globalunderscore.gupay.merchant.MerchantEntity;
import com.globalunderscore.gupay.merchant.MerchantRepository;
import com.globalunderscore.gupay.payment.*;
import com.globalunderscore.gupay.platform.PhoneNumbers;
import com.globalunderscore.gupay.platform.crypto.KeyedHasher;
import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.provider.ProviderEventEntity;
import com.globalunderscore.gupay.provider.ProviderEventRepository;
import com.globalunderscore.gupay.reconciliation.PaymentSettlementViewRepository;
import com.globalunderscore.gupay.reconciliation.ReconciliationExceptionEntity;
import com.globalunderscore.gupay.reconciliation.ReconciliationExceptionRepository;
import com.globalunderscore.gupay.refund.RefundEntity;
import com.globalunderscore.gupay.refund.RefundRepository;
import com.globalunderscore.gupay.refund.RefundStatus;
import com.globalunderscore.gupay.tenant.TenantEntity;
import com.globalunderscore.gupay.tenant.TenantRepository;
import com.globalunderscore.gupay.tenant.WebhookEndpointEntity;
import com.globalunderscore.gupay.tenant.WebhookEndpointRepository;
import com.globalunderscore.gupay.webhook.AppEventEntity;
import com.globalunderscore.gupay.webhook.AppEventRepository;
import com.globalunderscore.gupay.webhook.WebhookDeliveryEntity;
import com.globalunderscore.gupay.webhook.WebhookDeliveryRepository;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Read side of the admin console. Personal phone numbers only for roles allowed to see personal data. */
@Service
public class AdminQueryService {

    /** Filters of the payment search; all optional. */
    public record PaymentFilter(UUID id, String externalReference, String customerReference, String providerTransactionId,
                                String phone, UUID tenantId, UUID merchantId, String provider, PaymentStatus status, String currency,
                                Long minAmountMinor, Long maxAmountMinor, Instant from, Instant to) {
    }

    private final PaymentIntentRepository intents;
    private final PaymentAttemptRepository attempts;
    private final PaymentStatusChangeRepository changes;
    private final RefundRepository refunds;
    private final TenantRepository tenants;
    private final MerchantRepository merchants;
    private final AppEventRepository events;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookEndpointRepository endpoints;
    private final ProviderEventRepository providerEvents;
    private final JournalEntryRepository entries;
    private final JournalLineRepository lines;
    private final LedgerAccountRepository ledgerAccounts;
    private final LedgerService ledger;
    private final PaymentSettlementViewRepository settlementView;
    private final ReconciliationExceptionRepository exceptions;
    private final PaymentEvents paymentEvents;
    private final KeyedHasher hasher;
    private final SecretCipher cipher;
    private final JsonMapper json;
    private final TransactionTemplate tx;

    @SuppressWarnings("java:S107")
    public AdminQueryService(PaymentIntentRepository intents, PaymentAttemptRepository attempts, PaymentStatusChangeRepository changes,
                             RefundRepository refunds, TenantRepository tenants, MerchantRepository merchants, AppEventRepository events,
                             WebhookDeliveryRepository deliveries, WebhookEndpointRepository endpoints,
                             ProviderEventRepository providerEvents, JournalEntryRepository entries, JournalLineRepository lines,
                             LedgerAccountRepository ledgerAccounts, LedgerService ledger,
                             PaymentSettlementViewRepository settlementView, ReconciliationExceptionRepository exceptions,
                             PaymentEvents paymentEvents, KeyedHasher hasher, SecretCipher cipher, JsonMapper json,
                             TransactionTemplate tx) {
        this.intents = intents;
        this.attempts = attempts;
        this.changes = changes;
        this.refunds = refunds;
        this.tenants = tenants;
        this.merchants = merchants;
        this.events = events;
        this.deliveries = deliveries;
        this.endpoints = endpoints;
        this.providerEvents = providerEvents;
        this.entries = entries;
        this.lines = lines;
        this.ledgerAccounts = ledgerAccounts;
        this.ledger = ledger;
        this.settlementView = settlementView;
        this.exceptions = exceptions;
        this.paymentEvents = paymentEvents;
        this.hasher = hasher;
        this.cipher = cipher;
        this.json = json;
        this.tx = tx;
    }

    // ------------------------------------------------------------------------------------------ payments

    public AdminViews.Page<PaymentRow> searchPayments(PaymentFilter f, int page, int size) {
        return tx.execute(s -> {
            var result = intents.findAll(spec(f), PageRequest.of(page, Math.min(size, 200), Sort.by(Sort.Direction.DESC, "createdAt")));
            List<PaymentRow> rows = rows(result.getContent());
            return new AdminViews.Page<>(rows, page, size, result.getTotalElements());
        });
    }

    /** Up to {@code limit} rows, for exports. */
    public List<PaymentRow> exportPayments(PaymentFilter f, int limit) {
        return tx.execute(s -> rows(intents.findAll(spec(f), PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent()));
    }

    private Specification<PaymentIntentEntity> spec(PaymentFilter f) {
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (f.id() != null) {
                p.add(cb.equal(root.get("id"), f.id()));
            }
            if (f.externalReference() != null) {
                p.add(cb.like(root.get("externalReference"), escape(f.externalReference()) + "%", '\\'));
            }
            if (f.customerReference() != null) {
                p.add(cb.equal(root.get("customerReference"), f.customerReference()));
            }
            if (f.tenantId() != null) {
                p.add(cb.equal(root.get("tenantId"), f.tenantId()));
            }
            if (f.merchantId() != null) {
                p.add(cb.equal(root.get("merchantId"), f.merchantId()));
            }
            if (f.status() != null) {
                p.add(cb.equal(root.get("status"), f.status()));
            }
            if (f.currency() != null) {
                p.add(cb.equal(root.get("currency"), f.currency()));
            }
            if (f.minAmountMinor() != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("amountMinor"), f.minAmountMinor()));
            }
            if (f.maxAmountMinor() != null) {
                p.add(cb.lessThanOrEqualTo(root.get("amountMinor"), f.maxAmountMinor()));
            }
            if (f.from() != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("createdAt"), f.from()));
            }
            if (f.to() != null) {
                p.add(cb.lessThan(root.get("createdAt"), f.to()));
            }
            if (f.providerTransactionId() != null || f.phone() != null || f.provider() != null) {
                Subquery<UUID> sq = query.subquery(UUID.class);
                Root<PaymentAttemptEntity> a = sq.from(PaymentAttemptEntity.class);
                List<Predicate> ap = new ArrayList<>();
                if (f.providerTransactionId() != null) {
                    ap.add(cb.equal(a.get("providerTransactionId"), f.providerTransactionId()));
                }
                if (f.phone() != null) {
                    ap.add(cb.equal(a.get("phoneHash"), hasher.hash("phone", f.phone())));
                }
                if (f.provider() != null) {
                    ap.add(cb.equal(a.get("provider").as(String.class), f.provider()));
                }
                sq.select(a.get("intentId")).where(ap.toArray(new Predicate[0]));
                p.add(root.get("id").in(sq));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
    }

    private List<PaymentRow> rows(List<PaymentIntentEntity> list) {
        Map<UUID, String> tenantCodes = codes(tenants.findAllById(list.stream().map(PaymentIntentEntity::getTenantId).distinct().toList()),
                TenantEntity::getId, TenantEntity::getCode);
        Map<UUID, String> merchantCodes = codes(merchants.findAllById(list.stream().map(PaymentIntentEntity::getMerchantId).distinct().toList()),
                MerchantEntity::getId, MerchantEntity::getCode);
        List<PaymentRow> out = new ArrayList<>();
        for (PaymentIntentEntity i : list) {
            List<PaymentAttemptEntity> as = attempts.findByIntentIdOrderByAttemptNo(i.getId());
            PaymentAttemptEntity last = as.isEmpty() ? null : as.get(as.size() - 1);
            out.add(row(i, last, tenantCodes.get(i.getTenantId()), merchantCodes.get(i.getMerchantId())));
        }
        return out;
    }

    public PaymentDetail payment(UUID id, boolean personalData) {
        return tx.execute(s -> {
            PaymentIntentEntity i = intents.findById(id).orElseThrow(() -> ApiException.notFound("Payment"));
            List<PaymentAttemptEntity> as = attempts.findByIntentIdOrderByAttemptNo(id);
            PaymentAttemptEntity last = as.isEmpty() ? null : as.getLast();
            String tenant = tenants.findById(i.getTenantId()).map(TenantEntity::getCode).orElse(null);
            String merchant = merchants.findById(i.getMerchantId()).map(MerchantEntity::getCode).orElse(null);
            List<AttemptRow> attemptRows = as.stream().map(a -> new AttemptRow(a.getId(), a.getAttemptNo(), a.getProvider().name(),
                    a.getProviderMethod(), a.getProviderRequestId(), a.getProviderTransactionId(), a.getStatus().name(),
                    a.getProviderStatus(), a.getFailureCode(), a.getFailureMessage(), a.getPhoneMasked(),
                    personalData ? cipher.decrypt(a.getPhoneCipher()) : null, a.getCreatedAt(), a.getSubmittedAt(),
                    a.getLastCheckedAt(), a.getNextCheckAt(), a.getCheckCount(), a.getFinalisedAt())).toList();
            List<StatusChangeRow> history = changes.findByIntentIdOrderById(id).stream().map(c -> new StatusChangeRow(c.getAttemptId(),
                    c.getFromStatus(), c.getToStatus(), c.getReason(), c.getActor(), c.getOccurredAt())).toList();
            List<RefundEntity> rs = refunds.findByIntentIdOrderByCreatedAt(id);
            List<RefundRow> refundRows = rs.stream().map(r -> refundRow(r, i.getExternalReference())).toList();
            List<UUID> subjects = new ArrayList<>(List.of(id));
            rs.forEach(r -> subjects.add(r.getId()));
            List<AppEventEntity> evs = subjects.stream().flatMap(x -> events.findBySubjectIdOrderByCreatedAt(x).stream()).toList();
            Map<UUID, List<WebhookDeliveryEntity>> byEvent = deliveries.findByEventIdIn(evs.stream().map(AppEventEntity::getId).toList())
                    .stream().collect(Collectors.groupingBy(WebhookDeliveryEntity::getEventId));
            List<EventRow> eventRows = evs.stream().map(e -> new EventRow(e.getId(), e.getType(), e.getCreatedAt(),
                    byEvent.getOrDefault(e.getId(), List.of()).stream().map(d -> delivery(d, e.getType())).toList())).toList();
            List<ProviderEventRow> pe = new ArrayList<>();
            for (PaymentAttemptEntity a : as) {
                providerEvents.findByProviderRequestIdOrderByReceivedAt(a.getProviderRequestId()).forEach(x -> pe.add(providerEvent(x, personalData)));
            }
            for (RefundEntity r : rs) {
                providerEvents.findByProviderRequestIdOrderByReceivedAt(r.getProviderRequestId()).forEach(x -> pe.add(providerEvent(x, personalData)));
            }
            List<UUID> sources = new ArrayList<>();
            as.forEach(a -> sources.add(a.getId()));
            rs.forEach(r -> sources.add(r.getId()));
            List<LedgerEntryRow> ledgerRows = ledgerEntries(sources.stream().flatMap(x -> entries.findBySourceIdOrderByPostedAt(x).stream()).toList());
            var settlement = settlementView.findById(id).map(v -> new AdminViews.SettlementStatus(v.getSettlementId(),
                    v.getExpectedSettlementDate(), v.getSettlementDate(), v.getNetMinor())).orElse(null);
            List<ExceptionRow> exceptionRows = exceptions.findByIntentIdOrderByDetectedAt(id).stream().map(AdminQueryService::exception).toList();
            return new PaymentDetail(row(i, last, tenant, merchant), i.getDescription(), i.getCountry(), paymentEvents.metadata(i),
                    i.getExpiresAt(), i.getExpectedFeeMinor(), i.getActualFeeMinor(), attemptRows, history, refundRows, eventRows, pe,
                    ledgerRows, settlement, exceptionRows);
        });
    }

    /** Live (or last) attempt of a payment, for "verify with the provider". */
    public UUID attemptToVerify(UUID paymentId) {
        return tx.execute(s -> attempts.findFirstByIntentIdAndStatusNotIn(paymentId, PaymentOrchestrator.FINAL)
                .or(() -> {
                    var list = attempts.findByIntentIdOrderByAttemptNo(paymentId);
                    return list.isEmpty() ? Optional.empty() : Optional.of(list.get(list.size() - 1));
                })
                .map(PaymentAttemptEntity::getId)
                .orElseThrow(() -> ApiException.conflict("no_attempt", "This payment has no attempt to verify")));
    }

    // ------------------------------------------------------------------------------------------ refunds, deliveries, exceptions

    public AdminViews.Page<RefundRow> refunds(RefundStatus status, int page, int size) {
        return tx.execute(s -> {
            Specification<RefundEntity> spec = (root, q, cb) -> status == null ? cb.conjunction() : cb.equal(root.get("status"), status);
            var result = refunds.findAll(spec, PageRequest.of(page, Math.min(size, 200), Sort.by(Sort.Direction.DESC, "createdAt")));
            List<RefundRow> rows = result.getContent().stream().map(r -> refundRow(r,
                    intents.findById(r.getIntentId()).map(PaymentIntentEntity::getExternalReference).orElse(null))).toList();
            return new AdminViews.Page<>(rows, page, size, result.getTotalElements());
        });
    }

    public List<RefundRow> refundsForExport(RefundStatus status, int limit) {
        return tx.execute(s -> {
            Specification<RefundEntity> spec = (root, q, cb) -> status == null ? cb.conjunction() : cb.equal(root.get("status"), status);
            return refunds.findAll(spec, PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent().stream()
                    .map(r -> refundRow(r, intents.findById(r.getIntentId()).map(PaymentIntentEntity::getExternalReference).orElse(null)))
                    .toList();
        });
    }

    public List<ExceptionRow> exceptionsForExport(ReconciliationExceptionEntity.Status status, int limit) {
        return tx.execute(s -> exceptions.findByStatusOrderByDetectedAtDesc(status, PageRequest.of(0, limit)).getContent().stream()
                .map(AdminQueryService::exception).toList());
    }

    public AdminViews.Page<DeliveryRow> deliveries(WebhookDeliveryEntity.Status status, int page, int size) {
        return tx.execute(s -> {
            var pageable = PageRequest.of(page, Math.min(size, 200));
            var result = status == null ? deliveries.findAllByOrderByCreatedAtDesc(pageable)
                    : deliveries.findByStatusOrderByCreatedAtDesc(status, pageable);
            List<DeliveryRow> rows = result.getContent().stream()
                    .map(d -> delivery(d, events.findById(d.getEventId()).map(AppEventEntity::getType).orElse(null))).toList();
            return new AdminViews.Page<>(rows, page, size, result.getTotalElements());
        });
    }

    public AdminViews.Page<ExceptionRow> exceptions(ReconciliationExceptionEntity.Status status, int page, int size) {
        return tx.execute(s -> {
            var pageable = PageRequest.of(page, Math.min(size, 200));
            var result = status == null ? exceptions.findAllByOrderByDetectedAtDesc(pageable)
                    : exceptions.findByStatusOrderByDetectedAtDesc(status, pageable);
            return new AdminViews.Page<>(result.getContent().stream().map(AdminQueryService::exception).toList(), page, size,
                    result.getTotalElements());
        });
    }

    public List<AdminViews.LedgerAccountRow> ledgerAccounts() {
        return tx.execute(s -> ledgerAccounts.findAllByOrderByMerchantIdAscTypeAscCurrencyAsc().stream()
                .map(a -> new AdminViews.LedgerAccountRow(a.getId(), a.getMerchantId(), a.getOwnerType().name(), a.getProviderAccountId(),
                        a.getType().name(), a.getCurrency(), a.getName(), ledger.balance(a))).toList());
    }

    public AdminViews.Page<LedgerEntryRow> ledgerEntries(Instant from, Instant to, int page, int size) {
        return tx.execute(s -> {
            var result = entries.findByPostedAtBetweenOrderByPostedAtDesc(from, to, PageRequest.of(page, Math.min(size, 200)));
            return new AdminViews.Page<>(ledgerEntries(result.getContent()), page, size, result.getTotalElements());
        });
    }

    // ------------------------------------------------------------------------------------------ overview

    public AdminViews.Overview overview(Instant from, Instant to, String currency) {
        return tx.execute(s -> {
            Map<String, AdminViews.StatusTotal> payments = new LinkedHashMap<>();
            for (PaymentIntentEntity i : intents.findAll(spec(new PaymentFilter(null, null, null, null, null, null, null, null, null,
                    currency, null, null, from, to)))) {
                String key = i.getStatus() + "|" + i.getCurrency();
                AdminViews.StatusTotal t = payments.getOrDefault(key, new AdminViews.StatusTotal(i.getStatus().name(), i.getCurrency(), 0, 0));
                payments.put(key, new AdminViews.StatusTotal(t.status(), t.currency(), t.count() + 1, t.amountMinor() + i.getAmountMinor()));
            }
            Map<String, AdminViews.StatusTotal> refundTotals = new LinkedHashMap<>();
            Specification<RefundEntity> rs = (root, q, cb) -> cb.and(cb.greaterThanOrEqualTo(root.get("createdAt"), from),
                    cb.lessThan(root.get("createdAt"), to));
            for (RefundEntity r : refunds.findAll(rs)) {
                if (currency != null && !currency.equals(r.getCurrency())) {
                    continue;
                }
                String key = r.getStatus() + "|" + r.getCurrency();
                AdminViews.StatusTotal t = refundTotals.getOrDefault(key, new AdminViews.StatusTotal(r.getStatus().name(), r.getCurrency(), 0, 0));
                refundTotals.put(key, new AdminViews.StatusTotal(t.status(), t.currency(), t.count() + 1, t.amountMinor() + r.getAmountMinor()));
            }
            long pending = attempts.findOpenCreatedBefore(PaymentOrchestrator.FINAL, Instant.now()).size();
            Map<String, Long> open = new HashMap<>();
            for (Object[] row : exceptions.countOpenBySeverity()) {
                open.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
            }
            long failed = deliveries.countByStatus(WebhookDeliveryEntity.Status.FAILED);
            return new AdminViews.Overview(from, to, List.copyOf(payments.values()), List.copyOf(refundTotals.values()), pending, open,
                    failed, periodTotals(AccountType.PROVIDER_FEES, from, to, currency),
                    periodTotals(AccountType.SETTLED_FUNDS, from, to, currency));
        });
    }

    private List<AdminViews.CurrencyTotal> periodTotals(AccountType type, Instant from, Instant to, String currency) {
        Map<String, Long> totals = new LinkedHashMap<>();
        for (LedgerAccountEntity a : ledgerAccounts.findAllByOrderByMerchantIdAscTypeAscCurrencyAsc()) {
            if (a.getType() != type || (currency != null && !currency.equals(a.getCurrency()))) {
                continue;
            }
            totals.merge(a.getCurrency(), lines.debitMinusCreditBetween(a.getId(), from, to), Long::sum);
        }
        return totals.entrySet().stream().map(e -> new AdminViews.CurrencyTotal(e.getKey(), e.getValue())).toList();
    }

    // ------------------------------------------------------------------------------------------ mapping

    private PaymentRow row(PaymentIntentEntity i, PaymentAttemptEntity last, String tenant, String merchant) {
        PaymentAttemptEntity success = last != null && last.getStatus() == AttemptStatus.SUCCEEDED ? last : null;
        return new PaymentRow(i.getId(), tenant, merchant, i.getPurpose().name(), i.getExternalReference(), i.getStatus().name(),
                i.getAmountMinor(), i.getCurrency(), i.getCustomerReference(), last == null ? null : last.getProvider().name(),
                last == null ? null : last.getProviderMethod(), success == null ? null : success.getProviderTransactionId(),
                last == null ? null : last.getPhoneMasked(), i.getCreatedAt(), i.getSucceededAt(), i.getRefundedMinor());
    }

    static RefundRow refundRow(RefundEntity r, String reference) {
        return new RefundRow(r.getId(), r.getIntentId(), reference, r.getStatus().name(), r.getAmountMinor(), r.getCurrency(),
                r.getReason(), r.getRequestedBy(), r.getRequestedVia().name(), r.getApprovedBy(), r.getRejectedBy(),
                r.getRejectionReason(), r.isManual(), r.getManualReference(), r.getProviderTransactionId(), r.getFailureCode(),
                r.getCreatedAt(), r.getFinalisedAt());
    }

    private DeliveryRow delivery(WebhookDeliveryEntity d, String type) {
        String url = endpoints.findById(d.getEndpointId()).map(WebhookEndpointEntity::getUrl).orElse(null);
        return new DeliveryRow(d.getId(), d.getEventId(), type, d.getEndpointId(), url, d.getStatus().name(), d.getAttemptCount(),
                d.getLastStatusCode(), d.getLastError(), d.getNextAttemptAt(), d.getDeliveredAt(), d.getCreatedAt());
    }

    static ExceptionRow exception(ReconciliationExceptionEntity e) {
        return new ExceptionRow(e.getId(), e.getType().name(), e.getSeverity().name(), e.getStatus().name(), e.getProviderAccountId(),
                e.getIntentId(), e.getAttemptId(), e.getRefundId(), e.getProviderReference(), e.getExpectedMinor(), e.getActualMinor(),
                e.getCurrency(), e.getDetail(), e.getDetectedAt(), e.getResolvedAt(), e.getResolvedBy(), e.getResolutionNote());
    }

    private ProviderEventRow providerEvent(ProviderEventEntity e, boolean personalData) {
        return new ProviderEventRow(e.getId(), e.getKind(), e.getSignatureStatus(), e.getSignatureDetail(), e.getReceivedAt(),
                redact(cipher.decrypt(e.getBodyCipher()), personalData));
    }

    /** Phone numbers in a provider body are masked unless the role may see personal data. */
    String redact(String body, boolean personalData) {
        if (personalData) {
            return body;
        }
        try {
            JsonNode node = json.readTree(body);
            maskPhones(node);
            return json.writeValueAsString(node);
        } catch (JacksonException e) {
            return "(unreadable body)";
        }
    }

    private static void maskPhones(JsonNode node) {
        if (node instanceof ObjectNode object) {
            for (String name : new ArrayList<>(object.propertyNames())) {
                JsonNode child = object.get(name);
                if (name.equals("phoneNumber") && child.isString()) {
                    String digits = child.asString();
                    object.put(name, digits.length() > 5 ? PhoneNumbers.mask(digits, digits.substring(0, 3)) : "•••");
                } else {
                    maskPhones(child);
                }
            }
        } else if (node != null && node.isArray()) {
            node.forEach(AdminQueryService::maskPhones);
        }
    }

    private List<LedgerEntryRow> ledgerEntries(List<JournalEntryEntity> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<JournalLineEntity>> byEntry = lines.findByEntryIdIn(list.stream().map(JournalEntryEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(JournalLineEntity::getEntryId));
        Map<UUID, String> names = codes(ledgerAccounts.findAll(), LedgerAccountEntity::getId, LedgerAccountEntity::getName);
        return list.stream().map(e -> new LedgerEntryRow(e.getId(), e.getEntryType(), e.getDescription(), e.getCurrency(), e.getPostedAt(),
                        e.getPostedBy(), byEntry.getOrDefault(e.getId(), List.of()).stream()
                        .map(l -> new LedgerLineRow(l.getAccountId(), names.get(l.getAccountId()), l.getDebitMinor(), l.getCreditMinor())).toList()))
                .toList();
    }

    private static <T> Map<UUID, String> codes(Collection<T> items, Function<T, UUID> id, Function<T, String> code) {
        Map<UUID, String> out = new HashMap<>();
        items.forEach(i -> out.put(id.apply(i), code.apply(i)));
        return out;
    }

    private static String escape(String like) {
        return like.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
