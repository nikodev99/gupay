package com.globalunderscore.gupay.ledger;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.globalunderscore.gupay.ledger.Posting.*;
import com.globalunderscore.gupay.ledger.LedgerAccountEntity.*;
import com.globalunderscore.gupay.merchant.MerchantEntity;
import com.globalunderscore.gupay.merchant.MerchantRepository;
import com.globalunderscore.gupay.payment.PaymentEnums.MerchantRelationship;
import com.globalunderscore.gupay.platform.Ids;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posts balanced, immutable entries. One entry per (entry type, source): posting the same business event twice
 * returns the first entry. Must run inside the transaction of the state change it records.
 */
@Service
public class LedgerService {

    private final LedgerAccountRepository accounts;
    private final JournalEntryRepository entries;
    private final JournalLineRepository lines;
    private final MerchantRepository merchants;
    private final Clock clock;

    public LedgerService(LedgerAccountRepository accounts, JournalEntryRepository entries, JournalLineRepository lines,
                         MerchantRepository merchants, Clock clock) {
        this.accounts = accounts;
        this.entries = entries;
        this.lines = lines;
        this.merchants = merchants;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntryEntity post(Posting posting, String postedBy) {
        var existing = entries.findByEntryTypeAndSourceId(posting.entryType(), posting.sourceId());
        if (existing.isPresent()) {
            return existing.get();
        }
        Instant now = clock.instant();
        JournalEntryEntity entry = entries.save(new JournalEntryEntity(Ids.next(now), posting.entryType(), posting.sourceType(),
                posting.sourceId(), posting.currency(), posting.description(), now, postedBy, null));
        for (Posting.Line line : posting.lines()) {
            LedgerAccountEntity account = account(line.account());
            lines.save(new JournalLineEntity(entry.getId(), account.getId(), line.debitMinor(), line.creditMinor()));
        }
        return entry;
    }

    /**
     * Opens the accounts of a merchant's provider account for a currency ahead of time, so concurrent first postings
     * do not race on account creation.
     */
    @Transactional
    public void openAccounts(UUID merchantId, UUID providerAccountId, String currency) {
        for (AccountType type : List.of(AccountType.PROVIDER_WALLET, AccountType.MERCHANT_COLLECTIONS, AccountType.PROVIDER_FEES,
                AccountType.SETTLED_FUNDS, AccountType.SETTLEMENT_BANK_FEES, AccountType.SUSPENSE)) {
            account(new AccountKey(merchantId, providerAccountId, type, currency));
        }
    }

    /** Balance on the account's normal side (a wallet with money is positive, collections too). */
    @Transactional(readOnly = true)
    public long balance(LedgerAccountEntity account) {
        long debitMinusCredit = lines.debitMinusCredit(account.getId());
        return "D".equals(account.getNormalSide()) ? debitMinusCredit : -debitMinusCredit;
    }

    @Transactional(readOnly = true)
    public long balance(UUID merchantId, UUID providerAccountId, AccountType type, String currency) {
        return accounts.findByMerchantIdAndProviderAccountIdAndTypeAndCurrency(merchantId, providerAccountId, type, currency)
                .map(this::balance).orElse(0L);
    }

    private LedgerAccountEntity account(AccountKey key) {
        return accounts.findByMerchantIdAndProviderAccountIdAndTypeAndCurrency(key.merchantId(), key.providerAccountId(),
                key.type(), key.currency()).orElseGet(() -> {
            MerchantEntity merchant = merchants.findById(key.merchantId()).orElseThrow();
            OwnerType owner = merchant.getRelationship() == MerchantRelationship.GU_OWNED ? OwnerType.GU : OwnerType.MERCHANT;
            String name = merchant.getCode() + " · " + key.type() + " · " + key.currency();
            return accounts.saveAndFlush(new LedgerAccountEntity(Ids.next(), key.merchantId(), owner,
                    key.providerAccountId(), key.type(), key.currency(), name, clock.instant()));
        });
    }
}
