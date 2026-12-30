-- GU Pay V3: double-entry ledger. Records whose money it is and where it sits.
-- Entries are immutable and must balance (deferred check at commit). Mistakes are corrected by reversal entries.

create table ledger_account (
                                id                  uuid primary key,
                                merchant_id         uuid         not null references merchant (id),
                                owner_type          varchar(10)  not null check (owner_type in ('GU', 'MERCHANT')),
                                provider_account_id uuid         references provider_account (id),
                                type                varchar(30)  not null check (type in (
                                                                                          'PROVIDER_WALLET',        -- asset: funds held at the provider for this merchant
                                                                                          'MERCHANT_COLLECTIONS',   -- what was collected for the merchant (GU revenue clearing for GU_OWNED)
                                                                                          'PROVIDER_FEES',          -- provider processing fees
                                                                                          'SETTLED_FUNDS',          -- funds paid out by the provider to the merchant's bank
                                                                                          'SETTLEMENT_BANK_FEES',
                                                                                          'SUSPENSE',               -- reconciliation differences awaiting a decision
                                                                                          'PLATFORM_FEES',          -- Flow B (not enabled): GU fee on client collections
                                                                                          'MERCHANT_PAYABLE',       -- Flow B (not enabled): owed to a client
                                                                                          'PAYOUT_FUNDING',         -- Flow C (not enabled): client funds available for payouts
                                                                                          'PAYOUT_LIABILITY')),     -- Flow C (not enabled): payouts committed, not yet confirmed
                                currency            char(3)      not null check (currency ~ '^[A-Z]{3}$'),
                                normal_side         char(1)      not null check (normal_side in ('D', 'C')),
                                name                varchar(160) not null,
                                created_at          timestamptz  not null
);
create unique index ledger_account_uq on ledger_account (merchant_id, coalesce(provider_account_id, '00000000-0000-0000-0000-000000000000'::uuid), type, currency);
create trigger ledger_account_immutable before update or delete on ledger_account for each row execute function gp_forbid_change();

create table journal_entry (
                               id                uuid primary key,
                               entry_type        varchar(40)  not null,
                               source_type       varchar(30)  not null,
                               source_id         uuid         not null,
                               currency          char(3)      not null check (currency ~ '^[A-Z]{3}$'),
                               description       varchar(300) not null,
                               posted_at         timestamptz  not null,
                               posted_by         varchar(120) not null,
                               reverses_entry_id uuid         references journal_entry (id),
                               unique (entry_type, source_id)          -- one posting per business event: replays post nothing twice
);
create index journal_entry_source_ix on journal_entry (source_type, source_id);
create index journal_entry_posted_ix on journal_entry (posted_at);
create trigger journal_entry_immutable before update or delete on journal_entry for each row execute function gp_forbid_change();

create table journal_line (
                              id           bigint generated always as identity primary key,
                              entry_id     uuid   not null references journal_entry (id),
                              account_id   uuid   not null references ledger_account (id),
                              debit_minor  bigint not null default 0 check (debit_minor >= 0),
                              credit_minor bigint not null default 0 check (credit_minor >= 0),
                              check ((debit_minor > 0) <> (credit_minor > 0))
);
create index journal_line_entry_ix on journal_line (entry_id);
create index journal_line_account_ix on journal_line (account_id);
create trigger journal_line_immutable before update or delete on journal_line for each row execute function gp_forbid_change();

-- At commit: every entry has at least two lines, balances, and uses accounts of its own currency.
create function gp_check_entry_balanced() returns trigger language plpgsql as $$
declare
    v_entry uuid;
    v_lines integer;
    v_debit bigint;
    v_credit bigint;
    v_bad_currency integer;
begin
    if tg_table_name = 'journal_line' then
        v_entry := new.entry_id;
    else
        v_entry := new.id;
    end if;
    select count(*), coalesce(sum(l.debit_minor), 0), coalesce(sum(l.credit_minor), 0),
           count(*) filter (where a.currency <> e.currency)
    into v_lines, v_debit, v_credit, v_bad_currency
    from journal_entry e
             left join journal_line l on l.entry_id = e.id
             left join ledger_account a on a.id = l.account_id
    where e.id = v_entry;
    if v_lines < 2 then
        raise exception 'gp_ledger_unbalanced: entry % has % line(s)', v_entry, v_lines using errcode = '23514';
    end if;
    if v_debit <> v_credit then
        raise exception 'gp_ledger_unbalanced: entry % debits % <> credits %', v_entry, v_debit, v_credit using errcode = '23514';
    end if;
    if v_bad_currency > 0 then
        raise exception 'gp_ledger_currency: entry % uses an account of another currency', v_entry using errcode = '23514';
    end if;
    return null;
end $$;

create constraint trigger journal_entry_balanced after insert on journal_entry
    deferrable initially deferred for each row execute function gp_check_entry_balanced();
create constraint trigger journal_line_balanced after insert on journal_line
    deferrable initially deferred for each row execute function gp_check_entry_balanced();
