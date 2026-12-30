package com.globalunderscore.gupay.admin;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Request and response bodies of the administration API (/admin/v1). Never a secret, except "shown once" fields. */
public final class AdminViews {

    private AdminViews() {
    }

    public record Page<T>(List<T> items, int page, int size, long total) {
    }

    // ------------------------------------------------------------------------------------------ payments

    public record PaymentRow(UUID id, String tenant, String merchant, String purpose, String externalReference, String status,
                             long amountMinor, String currency, String customerReference, String provider, String providerMethod,
                             String providerTransactionId, String phoneMasked, Instant createdAt, Instant succeededAt,
                             long refundedMinor) {
    }

    public record AttemptRow(UUID id, int attemptNo, String provider, String providerMethod, UUID providerRequestId,
                             String providerTransactionId, String status, String providerStatus, String failureCode,
                             String failureMessage, String phoneMasked, String phoneNumber, Instant createdAt, Instant submittedAt,
                             Instant lastCheckedAt, Instant nextCheckAt, int checkCount, Instant finalisedAt) {
    }

    public record StatusChangeRow(UUID attemptId, String fromStatus, String toStatus, String reason, String actor, Instant at) {
    }

    public record RefundRow(UUID id, UUID paymentId, String externalReference, String status, long amountMinor, String currency,
                            String reason, String requestedBy, String requestedVia, String approvedBy, String rejectedBy,
                            String rejectionReason, boolean manual, String manualReference, String providerTransactionId,
                            String failureCode, Instant createdAt, Instant finalisedAt) {
    }

    public record EventRow(UUID id, String type, Instant createdAt, List<DeliveryRow> deliveries) {
    }

    public record DeliveryRow(UUID id, UUID eventId, String eventType, UUID endpointId, String url, String status, int attemptCount,
                              Integer lastStatusCode, String lastError, Instant nextAttemptAt, Instant deliveredAt,
                              Instant createdAt) {
    }

    public record ProviderEventRow(UUID id, String kind, String signatureStatus, String signatureDetail, Instant receivedAt,
                                   String redactedBody) {
    }

    public record LedgerEntryRow(UUID id, String entryType, String description, String currency, Instant postedAt,
                                 String postedBy, List<LedgerLineRow> lines) {
    }

    public record LedgerLineRow(UUID accountId, String accountName, long debitMinor, long creditMinor) {
    }

    public record SettlementStatus(UUID settlementId, LocalDate expectedDate, LocalDate settlementDate, long netMinor) {
    }

    public record PaymentDetail(PaymentRow payment, String description, String country, Map<String, String> metadata,
                                Instant expiresAt, Long expectedFeeMinor, Long actualFeeMinor, List<AttemptRow> attempts,
                                List<StatusChangeRow> history, List<RefundRow> refunds, List<EventRow> events,
                                List<ProviderEventRow> providerEvents, List<LedgerEntryRow> ledger, SettlementStatus settlement,
                                List<ExceptionRow> exceptions) {
    }

    public record ManualResolutionRequest(String target, String providerTransactionId, String reason, String evidence) {
    }

    public record ManualResolutionRow(UUID id, UUID attemptId, String target, String providerTransactionId, String reason,
                                      String evidence, String status, String requestedBy, Instant requestedAt, String decidedBy,
                                      Instant decidedAt, String decisionNote) {
    }

    public record AdminRefundRequest(UUID paymentId, Long amountMinor, String reason) {
    }

    public record ManualCompletion(String externalReference, String evidence) {
    }

    public record Note(String note) {
    }

    public record Reason(String reason) {
    }

    // ------------------------------------------------------------------------------------------ configuration

    public record MerchantInput(String code, String relationship, String legalName, String displayName, String statementDescriptor,
                                String country, String status, String kybStatus, String settlementProfileRef,
                                Boolean refundApprovalRequired) {
    }

    public record MerchantRow(UUID id, String code, String relationship, String legalName, String displayName,
                              String statementDescriptor, String country, String status, String kybStatus, Instant kybReviewedAt,
                              String settlementProfileRef, boolean refundApprovalRequired, int version) {
    }

    /** {@code credentialRef}: key of gupay.secrets in server configuration — the secret itself is never sent here. */
    public record ProviderAccountInput(String provider, String environment, String label, String credentialRef,
                                       String providerMerchantRef, String status, Integer settlementDelayDays) {
    }

    public record ProviderAccountRow(UUID id, UUID merchantId, String provider, String environment, String label,
                                     String credentialRef, boolean credentialConfigured, String providerMerchantRef, String status,
                                     int settlementDelayDays, boolean usableHere) {
    }

    public record CapabilityInput(UUID providerAccountId, String flow, String method, String providerMethod, String country,
                                  String currency, Long minAmountMinor, Long maxAmountMinor, Boolean enabled,
                                  String approvalReference) {
    }

    public record CapabilityRow(UUID id, UUID merchantId, UUID providerAccountId, String flow, boolean flowImplemented,
                                String method, String providerMethod, String country, String currency, Long minAmountMinor,
                                Long maxAmountMinor, boolean enabled, String approvalReference) {
    }

    public record FeeRuleInput(String operation, String providerMethod, String currency, Integer percentBps, Long fixedMinor,
                               LocalDate validFrom, LocalDate validTo, String sourceReference) {
    }

    public record FeeRuleRow(UUID id, String operation, String providerMethod, String currency, int percentBps, long fixedMinor,
                             LocalDate validFrom, LocalDate validTo, String sourceReference, String createdBy) {
    }

    public record TenantInput(String code, String name, String kind, String status, List<String> returnOrigins,
                              List<MerchantPurposeInput> merchantPurposes) {
    }

    public record MerchantPurposeInput(UUID merchantId, String purpose) {
    }

    public record TenantRow(UUID id, String code, String name, String kind, String status, List<String> returnOrigins,
                            List<MerchantPurposeInput> merchantPurposes) {
    }

    public record CredentialInput(String label, List<String> scopes, Instant expiresAt) {
    }

    public record CredentialRow(UUID id, String keyId, String label, List<String> scopes, String status, Instant createdAt,
                                String createdBy, Instant expiresAt, Instant revokedAt, Instant lastUsedAt) {
    }

    /** {@code apiKey}: shown once, at creation. Not stored in clear and never shown again. */
    public record CreatedCredential(CredentialRow credential, String apiKey) {
    }

    public record EndpointInput(String url, String description) {
    }

    public record EndpointRow(UUID id, UUID tenantId, String url, String description, String status, Instant createdAt,
                              List<SecretRow> secrets) {
    }

    public record SecretRow(int secretNo, String status, Instant createdAt, Instant retireAt) {
    }

    /** {@code signingSecret}: shown once, to configure the application. */
    public record CreatedSecret(EndpointRow endpoint, String signingSecret) {
    }

    // ------------------------------------------------------------------------------------------ operations

    public record ExceptionRow(UUID id, String type, String severity, String status, UUID providerAccountId, UUID paymentId,
                               UUID attemptId, UUID refundId, String providerReference, Long expectedMinor, Long actualMinor,
                               String currency, String detail, Instant detectedAt, Instant resolvedAt, String resolvedBy,
                               String resolutionNote) {
    }

    public record RunRequest(UUID providerAccountId, LocalDate businessDate) {
    }

    public record RunRow(UUID id, UUID providerAccountId, LocalDate businessDate, String status, int checked, int matched,
                         int exceptions, Instant startedAt, Instant finishedAt, String triggeredBy, String error) {
    }

    public record SyncRequest(UUID providerAccountId, LocalDate from, LocalDate to) {
    }

    public record SettlementRow(UUID id, UUID providerAccountId, String providerSettlementId, String status, LocalDate date,
                                String walletCurrency, String walletProvider, long walletAmountMinor, String accountCurrency,
                                Long settledAmountMinor, Long bankFeeMinor, String destination, boolean posted) {
    }

    public record StatementImportRow(UUID id, UUID providerAccountId, LocalDate periodStart, LocalDate periodEnd, String sourceName,
                                     int lines, int matched, int exceptions, String importedBy, Instant importedAt) {
    }

    public record LedgerAccountRow(UUID id, UUID merchantId, String ownerType, UUID providerAccountId, String type, String currency,
                                   String name, long balanceMinor) {
    }

    public record WalletRow(String country, String currency, String providerMethod, long providerBalanceMinor,
                            long ledgerBalanceMinor, Instant takenAt) {
    }

    public record MethodRow(String providerMethod, String displayName, String availability, Long minMinor, Long maxMinor,
                            int decimals) {
    }

    public record AuditRow(long id, String actorSubject, String actorName, String actorRoles, String action, String targetType,
                           String targetId, String reason, String details, String clientIp, Instant occurredAt) {
    }

    public record Overview(Instant from, Instant to, List<StatusTotal> payments, List<StatusTotal> refunds, long pendingAttempts,
                           Map<String, Long> openExceptionsBySeverity, long failedWebhookDeliveries, List<CurrencyTotal> providerFees,
                           List<CurrencyTotal> settled) {
    }

    public record StatusTotal(String status, String currency, long count, long amountMinor) {
    }

    public record CurrencyTotal(String currency, long amountMinor) {
    }
}
