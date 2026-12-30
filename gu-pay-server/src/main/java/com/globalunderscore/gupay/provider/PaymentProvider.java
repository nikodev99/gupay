package com.globalunderscore.gupay.provider;

import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.payment.PaymentEnums.Provider;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Provider adapter. The GU Pay domain only sees these types: no provider request/response class leaks out.
 * Every call is made outside any database transaction. A transient failure (network, 5xx, timeout) throws
 * {@link ProviderUnavailableException}; the caller then treats the outcome as unknown and checks later.
 */
public interface PaymentProvider {

    Provider code();

    /** Collection methods live at the provider for this account, country and currency (availability, limits). */
    List<MethodOption> collectionMethods(ProviderAccountEntity account, String country, String currency);

    /** Country calling code known to the provider (PawaPay active configuration "prefix"). */
    Optional<String> callingCode(ProviderAccountEntity account, String country);

    /** Which provider method a phone number belongs to, and its normalised form. Empty when the provider cannot say. */
    Optional<PhoneLookup> predict(ProviderAccountEntity account, String msisdn);

    Submission initiateCollection(ProviderAccountEntity account, CollectionRequest request);

    ProviderObservation collectionStatus(ProviderAccountEntity account, UUID providerRequestId);

    Submission initiateRefund(ProviderAccountEntity account, RefundRequest request);

    ProviderObservation refundStatus(ProviderAccountEntity account, UUID providerRefundId);

    List<WalletBalance> walletBalances(ProviderAccountEntity account);

    List<SettlementRecord> settlements(ProviderAccountEntity account, LocalDate from, LocalDate to);

    // ------------------------------------------------------------------ types

    record MethodOption(String providerMethod, String displayName, String logoUrl, Availability availability, Long minMinor,
                        Long maxMinor, int decimals, List<String> instructionsFr, List<String> instructionsEn) {
    }

    enum Availability { OPERATIONAL, DELAYED, CLOSED }

    record PhoneLookup(String msisdn, String providerMethod, String country) {
    }

    record CollectionRequest(UUID providerRequestId, String msisdn, String providerMethod, long amountMinor, String currency,
                             String country, String customerMessage, String clientReference) {
    }

    record RefundRequest(UUID providerRefundId, UUID providerDepositId, long amountMinor, String currency, String clientReference) {
    }

    /** Result of an initiation. ACCEPTED/DUPLICATE are not final outcomes: the transaction still has to complete. */
    record Submission(Kind kind, String rawStatus, String failureCode, String failureMessage) {

        /** NOT_SUPPORTED: the provider cannot do this operation this way at all (refund to be handled manually). */
        public enum Kind { ACCEPTED, DUPLICATE, REJECTED, NOT_SUPPORTED, UNKNOWN }

        public static Submission unknown(String why) {
            return new Submission(Kind.UNKNOWN, null, "OUTCOME_UNKNOWN", why);
        }
    }

    record WalletBalance(String country, String currency, String providerMethod, long balanceMinor) {
    }

    record SettlementWallet(String country, String currency, String providerMethod, String status, Long amountMinor) {
    }

    record SettlementRecord(String settlementId, String status, LocalDate date, String accountCurrency, String destinationMasked,
                            Long settledAmountMinor, Long bankFeeMinor, List<SettlementWallet> wallets) {
    }

    /** Transient provider failure: retry later; never interpreted as a payment failure. */
    class ProviderUnavailableException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public ProviderUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
