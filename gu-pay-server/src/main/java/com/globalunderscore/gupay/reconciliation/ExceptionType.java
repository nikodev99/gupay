package com.globalunderscore.gupay.reconciliation;

/** Kinds of reconciliation exceptions, with the default severity shown in the admin queue. */
public enum ExceptionType {
    MISSING_AT_PROVIDER(Severity.CRITICAL),
    STATUS_MISMATCH(Severity.CRITICAL),
    AMOUNT_MISMATCH(Severity.CRITICAL),
    CURRENCY_MISMATCH(Severity.CRITICAL),
    STUCK_PENDING(Severity.WARNING),
    LATE_PROVIDER_RESULT(Severity.CRITICAL),
    CALLBACK_UNKNOWN_TRANSACTION(Severity.WARNING),
    CALLBACK_SIGNATURE_INVALID(Severity.WARNING),
    DUPLICATE_TRANSACTION(Severity.CRITICAL),
    MISSING_IN_GU_PAY(Severity.CRITICAL),
    UNEXPECTED_FEE(Severity.WARNING),
    SUCCESS_WITHOUT_SETTLEMENT(Severity.WARNING),
    WALLET_BALANCE_MISMATCH(Severity.WARNING),
    REFUND_STATUS_MISMATCH(Severity.CRITICAL),
    SETTLEMENT_NEEDS_MANUAL_POSTING(Severity.WARNING),
    WEBHOOK_DELIVERY_FAILED(Severity.CRITICAL);

    public enum Severity { INFO, WARNING, CRITICAL }

    private final Severity severity;

    ExceptionType(Severity severity) {
        this.severity = severity;
    }

    public Severity severity() {
        return severity;
    }
}
