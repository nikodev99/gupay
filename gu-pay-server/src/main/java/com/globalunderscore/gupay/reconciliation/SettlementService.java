package com.globalunderscore.gupay.reconciliation;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.globalunderscore.gupay.ledger.JournalEntryEntity;
import com.globalunderscore.gupay.ledger.Postings;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.reconciliation.ExceptionRecorder.Refs;
import com.globalunderscore.gupay.ledger.LedgerService;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.provider.PaymentProvider;
import com.globalunderscore.gupay.provider.ProviderRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Settlements from the provider (PawaPay GET /v2/settlements, one row per settled wallet). A COMPLETED wallet
 * settlement is posted once (Dr SETTLED_FUNDS / Cr PROVIDER_WALLET, bank fee separately) when the destination
 * currency is the wallet's; with currency conversion the posting is left to finance (exception).
 */
@Service
public class SettlementService {

    private final SettlementRepository settlements;
    private final ProviderRegistry registry;
    private final LedgerService ledger;
    private final ExceptionRecorder exceptions;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SettlementService(SettlementRepository settlements, ProviderRegistry registry, LedgerService ledger,
                             ExceptionRecorder exceptions, TransactionTemplate tx, Clock clock) {
        this.settlements = settlements;
        this.registry = registry;
        this.ledger = ledger;
        this.exceptions = exceptions;
        this.tx = tx;
        this.clock = clock;
    }

    /** @return number of exceptions opened */
    public int sync(ProviderAccountEntity account, LocalDate from, LocalDate to, UUID runId) {
        List<PaymentProvider.SettlementRecord> records;
        try {
            records = registry.get(account.getProvider()).settlements(account, from, to);
        } catch (PaymentProvider.ProviderUnavailableException e) {
            return 0;
        }
        Integer opened = tx.execute(_ -> {
            int n = 0;
            for (PaymentProvider.SettlementRecord record : records) {
                for (PaymentProvider.SettlementWallet wallet : record.wallets()) {
                    n += upsert(account, record, wallet, runId);
                }
            }
            return n;
        });
        return opened == null ? 0 : opened;
    }

    private int upsert(ProviderAccountEntity account, PaymentProvider.SettlementRecord record, PaymentProvider.SettlementWallet wallet,
                       UUID runId) {
        Instant now = clock.instant();
        String walletProvider = wallet.providerMethod() == null ? "" : wallet.providerMethod();
        SettlementEntity entity = settlements.findByProviderAccountIdAndProviderSettlementIdAndWalletCurrencyAndWalletProvider(
                        account.getId(), record.settlementId(), wallet.currency(), walletProvider)
                .orElseGet(() -> settlements.save(new SettlementEntity(Ids.next(now), account.getId(), record.settlementId(),
                        wallet.country(), wallet.currency(), walletProvider, now)));
        String status = "COMPLETED".equals(wallet.status()) && "COMPLETED".equals(record.status()) ? "COMPLETED"
                : wallet.status() == null ? record.status() : wallet.status();
        entity.refresh(status, record.date(), wallet.amountMinor() == null ? 0 : wallet.amountMinor(), record.accountCurrency(),
                record.settledAmountMinor(), record.bankFeeMinor(), record.destinationMasked(), now);
        if (!"COMPLETED".equals(entity.getStatus()) || entity.getPostedEntryId() != null || entity.getWalletAmountMinor() == 0) {
            if (entity.getPostedEntryId() != null && "REVERTED".equals(status)) {
                return exceptions.raise(ExceptionType.SETTLEMENT_NEEDS_MANUAL_POSTING, "settlement:" + entity.getId(), account.getId(),
                        new ExceptionRecorder.Refs(null, null, null, entity.getWalletCurrency(), runId), record.settlementId(),
                        entity.getWalletAmountMinor(), null, "a posted settlement was reverted by the provider") ? 1 : 0;
            }
            return 0;
        }
        if (!entity.getWalletCurrency().equals(entity.getAccountCurrency())) {
            return exceptions.raise(ExceptionType.SETTLEMENT_NEEDS_MANUAL_POSTING, "settlement:" + entity.getId(), account.getId(),
                    new Refs(null, null, null, entity.getWalletCurrency(), runId), record.settlementId(), entity.getWalletAmountMinor(),
                    entity.getSettledAmountMinor(), "settled in " + entity.getAccountCurrency() + " from a " + entity.getWalletCurrency()
                            + " wallet: post the conversion manually") ? 1 : 0;
        }
        long bankFee = entity.getBankFeeMinor() == null ? 0 : entity.getBankFeeMinor();
        JournalEntryEntity entry = ledger.post(Postings.settlement(entity.getId(), account.getMerchantId(), account.getId(),
                entity.getWalletCurrency(), entity.getWalletAmountMinor(), bankFee, record.settlementId()), "system");
        entity.posted(entry.getId());
        return 0;
    }
}
