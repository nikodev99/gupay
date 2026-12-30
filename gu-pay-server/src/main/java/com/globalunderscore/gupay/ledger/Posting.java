package com.globalunderscore.gupay.ledger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A balanced journal entry before persistence. Accounts are designated by {@link AccountKey}; the ledger service
 * finds or opens them. The database checks the balance again at commit.
 */
public record Posting(String entryType, String sourceType, UUID sourceId, String currency, String description,
                      List<Line> lines) {

    public enum AccountType {
        PROVIDER_WALLET('D'),
        MERCHANT_COLLECTIONS('C'),
        PROVIDER_FEES('D'),
        SETTLED_FUNDS('D'),
        SETTLEMENT_BANK_FEES('D'),
        SUSPENSE('D'),
        PLATFORM_FEES('C'),
        MERCHANT_PAYABLE('C'),
        PAYOUT_FUNDING('C'),
        PAYOUT_LIABILITY('C');

        private final char normalSide;

        AccountType(char normalSide) {
            this.normalSide = normalSide;
        }

        public char normalSide() {
            return normalSide;
        }
    }

    /** Ledger account designation: merchant, optional provider account, type, currency. */
    public record AccountKey(UUID merchantId, UUID providerAccountId, AccountType type, String currency) {
    }

    public record Line(AccountKey account, long debitMinor, long creditMinor) {
    }

    public Posting {
        lines = List.copyOf(lines);
        if (lines.size() < 2) {
            throw new IllegalArgumentException("an entry needs at least two lines");
        }
        long debit = 0;
        long credit = 0;
        for (Line line : lines) {
            if ((line.debitMinor() > 0) == (line.creditMinor() > 0) || line.debitMinor() < 0 || line.creditMinor() < 0) {
                throw new IllegalArgumentException("a line is either a positive debit or a positive credit");
            }
            if (!line.account().currency().equals(currency)) {
                throw new IllegalArgumentException("line currency " + line.account().currency() + " differs from " + currency);
            }
            debit = Math.addExact(debit, line.debitMinor());
            credit = Math.addExact(credit, line.creditMinor());
        }
        if (debit != credit) {
            throw new IllegalArgumentException("unbalanced entry: debits " + debit + " credits " + credit);
        }
    }

    public static Builder builder(String entryType, String sourceType, UUID sourceId, String currency, String description) {
        return new Builder(entryType, sourceType, sourceId, currency, description);
    }

    public static final class Builder {
        private final String entryType;
        private final String sourceType;
        private final UUID sourceId;
        private final String currency;
        private final String description;
        private final List<Line> lines = new ArrayList<>();

        private Builder(String entryType, String sourceType, UUID sourceId, String currency, String description) {
            this.entryType = entryType;
            this.sourceType = sourceType;
            this.sourceId = sourceId;
            this.currency = currency;
            this.description = description;
        }

        public Builder debit(AccountKey account, long minor) {
            if (minor != 0) {
                lines.add(new Line(account, minor, 0));
            }
            return this;
        }

        public Builder credit(AccountKey account, long minor) {
            if (minor != 0) {
                lines.add(new Line(account, 0, minor));
            }
            return this;
        }

        public Posting build() {
            return new Posting(entryType, sourceType, sourceId, currency, description, lines);
        }
    }
}
