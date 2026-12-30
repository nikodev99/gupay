package com.globalunderscore.gupay.ledger;

import com.globalunderscore.gupay.ledger.Posting.*;
import java.util.UUID;

/**
 * The financial meaning of each event, in one place (Accounting Rules Catalogue of GU Pay).
 *
 * <pre>
 * Collection succeeded   Dr PROVIDER_WALLET        Cr MERCHANT_COLLECTIONS   gross
 * Refund succeeded       Dr MERCHANT_COLLECTIONS   Cr PROVIDER_WALLET        refunded amount
 * Manual refund          Dr MERCHANT_COLLECTIONS   Cr SETTLED_FUNDS          paid back outside the provider
 * Provider fee (actual)  Dr PROVIDER_FEES          Cr PROVIDER_WALLET        fee from the provider statement
 * Settlement completed   Dr SETTLED_FUNDS          Cr PROVIDER_WALLET        amount taken from the wallet
 *                        Dr SETTLEMENT_BANK_FEES   Cr SETTLED_FUNDS          bank fee, same currency only
 * </pre>
 * For a GU_OWNED merchant MERCHANT_COLLECTIONS is GU's collection clearing; revenue recognition stays with the
 * application that issued the invoice. Expected fees are not posted: only actual fees from statements are.
 */
public final class Postings {

    private Postings() {
    }

    public static Posting collection(UUID attemptId, UUID merchantId, UUID providerAccountId, String currency, long grossMinor,
                                     String reference) {
        return Posting.builder("COLLECTION", "PAYMENT_ATTEMPT", attemptId, currency, "Collection " + reference)
                .debit(key(merchantId, providerAccountId, AccountType.PROVIDER_WALLET, currency), grossMinor)
                .credit(key(merchantId, providerAccountId, AccountType.MERCHANT_COLLECTIONS, currency), grossMinor)
                .build();
    }

    public static Posting refund(UUID refundId, UUID merchantId, UUID providerAccountId, String currency, long amountMinor,
                                 String reference) {
        return Posting.builder("REFUND", "REFUND", refundId, currency, "Refund " + reference)
                .debit(key(merchantId, providerAccountId, AccountType.MERCHANT_COLLECTIONS, currency), amountMinor)
                .credit(key(merchantId, providerAccountId, AccountType.PROVIDER_WALLET, currency), amountMinor)
                .build();
    }

    /** Refund paid back by finance outside the provider (bank transfer...): taken from settled funds, not the wallet. */
    public static Posting manualRefund(UUID refundId, UUID merchantId, UUID providerAccountId, String currency, long amountMinor,
                                       String reference) {
        return Posting.builder("REFUND", "REFUND", refundId, currency, "Manual refund " + reference)
                .debit(key(merchantId, providerAccountId, AccountType.MERCHANT_COLLECTIONS, currency), amountMinor)
                .credit(key(merchantId, providerAccountId, AccountType.SETTLED_FUNDS, currency), amountMinor)
                .build();
    }

    /** {@code sourceId}: the statement line id, made a UUID by the caller. */
    public static Posting providerFee(UUID sourceId, UUID merchantId, UUID providerAccountId, String currency, long feeMinor,
                                      String reference) {
        return Posting.builder("PROVIDER_FEE", "STATEMENT_LINE", sourceId, currency, "Provider fee " + reference)
                .debit(key(merchantId, providerAccountId, AccountType.PROVIDER_FEES, currency), feeMinor)
                .credit(key(merchantId, providerAccountId, AccountType.PROVIDER_WALLET, currency), feeMinor)
                .build();
    }

    public static Posting settlement(UUID settlementId, UUID merchantId, UUID providerAccountId, String currency,
                                     long walletAmountMinor, long bankFeeMinor, String reference) {
        return Posting.builder("SETTLEMENT", "SETTLEMENT", settlementId, currency, "Settlement " + reference)
                .debit(key(merchantId, providerAccountId, AccountType.SETTLED_FUNDS, currency), walletAmountMinor)
                .credit(key(merchantId, providerAccountId, AccountType.PROVIDER_WALLET, currency), walletAmountMinor)
                .debit(key(merchantId, providerAccountId, AccountType.SETTLEMENT_BANK_FEES, currency), bankFeeMinor)
                .credit(key(merchantId, providerAccountId, AccountType.SETTLED_FUNDS, currency), bankFeeMinor)
                .build();
    }

    public static AccountKey key(UUID merchantId, UUID providerAccountId, AccountType type, String currency) {
        return new AccountKey(merchantId, providerAccountId, type, currency);
    }
}
