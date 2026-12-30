-- GU Pay V5: reconciliation runs and exceptions, provider statements, settlements, wallet snapshots, admin audit.

create table reconciliation_run (
                                    id                  uuid primary key,
                                    provider_account_id uuid         not null references provider_account (id),
                                    business_date       date         not null,
                                    status              varchar(12)  not null check (status in ('RUNNING', 'COMPLETED', 'FAILED')),
                                    checked_count       integer      not null default 0,
                                    matched_count       integer      not null default 0,
                                    exception_count     integer      not null default 0,
                                    started_at          timestamptz  not null,
                                    finished_at         timestamptz,
                                    triggered_by        varchar(120) not null,
                                    error               varchar(300),
                                    version             integer      not null default 0
);
create unique index reconciliation_run_running_uq on reconciliation_run (provider_account_id) where status = 'RUNNING';
create index reconciliation_run_date_ix on reconciliation_run (business_date desc);
create trigger reconciliation_run_no_delete before delete on reconciliation_run for each row execute function gp_forbid_delete();

create table reconciliation_exception (
                                          id                  uuid primary key,
                                          type                varchar(40)  not null check (type in (
                                                                                                    'MISSING_AT_PROVIDER', 'STATUS_MISMATCH', 'AMOUNT_MISMATCH', 'CURRENCY_MISMATCH', 'STUCK_PENDING',
                                                                                                    'LATE_PROVIDER_RESULT', 'CALLBACK_UNKNOWN_TRANSACTION', 'CALLBACK_SIGNATURE_INVALID',
                                                                                                    'DUPLICATE_TRANSACTION', 'MISSING_IN_GU_PAY', 'UNEXPECTED_FEE', 'SUCCESS_WITHOUT_SETTLEMENT',
                                                                                                    'WALLET_BALANCE_MISMATCH', 'REFUND_STATUS_MISMATCH', 'SETTLEMENT_NEEDS_MANUAL_POSTING',
                                                                                                    'WEBHOOK_DELIVERY_FAILED')),
                                          severity            varchar(10)  not null check (severity in ('INFO', 'WARNING', 'CRITICAL')),
                                          status              varchar(12)  not null check (status in ('OPEN', 'RESOLVED', 'DISMISSED')),
                                          dedup_key           varchar(200) not null,
                                          provider_account_id uuid         references provider_account (id),
                                          intent_id           uuid         references payment_intent (id),
                                          attempt_id          uuid         references payment_attempt (id),
                                          refund_id           uuid         references refund (id),
                                          provider_reference  varchar(120),
                                          expected_minor      bigint,
                                          actual_minor        bigint,
                                          currency            char(3),
                                          detail              varchar(500) not null,
                                          run_id              uuid         references reconciliation_run (id),
                                          detected_at         timestamptz  not null,
                                          resolved_at         timestamptz,
                                          resolved_by         varchar(120),
                                          resolution_note     varchar(500),
                                          version             integer      not null default 0,
                                          check ((status = 'OPEN') = (resolved_at is null)),
                                          check (status = 'OPEN' or (resolved_by is not null and resolution_note is not null))
);
-- The same problem is reported once while it is open.
create unique index reconciliation_exception_open_uq on reconciliation_exception (dedup_key) where status = 'OPEN';
create index reconciliation_exception_status_ix on reconciliation_exception (status, detected_at desc);
create trigger reconciliation_exception_no_delete before delete on reconciliation_exception for each row execute function gp_forbid_delete();

-- Provider statement lines, imported in GU Pay's normalised format. Immutable.
create table statement_import (
                                  id                  uuid primary key,
                                  provider_account_id uuid         not null references provider_account (id),
                                  period_start        date         not null,
                                  period_end          date         not null,
                                  source_name         varchar(200) not null,
                                  content_sha256      varchar(64)  not null,
                                  line_count          integer      not null,
                                  matched_count       integer      not null,
                                  exception_count     integer      not null,
                                  imported_by         varchar(120) not null,
                                  imported_at         timestamptz  not null,
                                  unique (provider_account_id, content_sha256),
                                  check (period_end >= period_start)
);
create trigger statement_import_immutable before update or delete on statement_import for each row execute function gp_forbid_change();

create table statement_line (
                                id                      bigint generated always as identity primary key,
                                import_id               uuid         not null references statement_import (id),
                                line_no                 integer      not null,
                                operation               varchar(20)  not null check (operation in ('COLLECTION', 'REFUND', 'PAYOUT', 'FEE', 'SETTLEMENT', 'ADJUSTMENT', 'OTHER')),
                                provider_request_id     uuid,
                                provider_transaction_id varchar(120),
                                amount_minor            bigint       not null,
                                fee_minor               bigint       not null default 0 check (fee_minor >= 0),
                                currency                char(3)      not null,
                                occurred_at             timestamptz  not null,
                                match_status            varchar(12)  not null check (match_status in ('MATCHED', 'UNMATCHED', 'DUPLICATE', 'MISMATCH', 'IGNORED')),
                                matched_attempt_id      uuid         references payment_attempt (id),
                                matched_refund_id       uuid         references refund (id),
                                unique (import_id, line_no)
);
create index statement_line_request_ix on statement_line (provider_request_id);
create trigger statement_line_immutable before update or delete on statement_line for each row execute function gp_forbid_change();

-- PawaPay settlements, one row per settled wallet (GET /v2/settlements).
create table settlement (
                            id                     uuid primary key,
                            provider_account_id    uuid         not null references provider_account (id),
                            provider_settlement_id varchar(60)  not null,
                            status                 varchar(15)  not null check (status in ('IN_PROGRESS', 'COMPLETED', 'CANCELLED', 'SKIPPED', 'REVERTED')),
                            settlement_date        date         not null,
                            wallet_country         char(3)      not null,
                            wallet_currency        char(3)      not null,
                            wallet_provider        varchar(40)  not null default '',
                            wallet_amount_minor    bigint       not null default 0 check (wallet_amount_minor >= 0),
                            account_currency       varchar(10)  not null,
                            settled_amount_minor   bigint,
                            bank_fee_minor         bigint,
                            destination_masked     varchar(160),
                            posted_entry_id        uuid         references journal_entry (id),
                            created_at             timestamptz  not null,
                            updated_at             timestamptz  not null,
                            version                integer      not null default 0,
                            unique (provider_account_id, provider_settlement_id, wallet_currency, wallet_provider)
);
create index settlement_date_ix on settlement (settlement_date desc);
create trigger settlement_no_delete before delete on settlement for each row execute function gp_forbid_delete();

create table wallet_balance_snapshot (
                                         id                     bigint generated always as identity primary key,
                                         provider_account_id    uuid        not null references provider_account (id),
                                         country                char(3)     not null,
                                         currency               char(3)     not null,
                                         wallet_provider        varchar(40) not null default '',
                                         provider_balance_minor bigint      not null,
                                         ledger_balance_minor   bigint      not null,
                                         taken_at               timestamptz not null
);
create index wallet_balance_snapshot_ix on wallet_balance_snapshot (provider_account_id, taken_at desc);
create trigger wallet_balance_snapshot_immutable before update or delete on wallet_balance_snapshot
    for each row execute function gp_forbid_change();

-- Every privileged action of the admin console.
create table admin_audit (
                             id            bigint generated always as identity primary key,
                             actor_subject varchar(120) not null,
                             actor_name    varchar(160),
                             actor_roles   varchar(200) not null,
                             action        varchar(60)  not null,
                             target_type   varchar(40)  not null,
                             target_id     varchar(80)  not null,
                             reason        varchar(500),
                             details       jsonb        not null default '{}'::jsonb,
                             client_ip     varchar(45),
                             occurred_at   timestamptz  not null
);
create index admin_audit_occurred_ix on admin_audit (occurred_at desc);
create index admin_audit_target_ix on admin_audit (target_type, target_id);
create trigger admin_audit_immutable before update or delete on admin_audit for each row execute function gp_forbid_change();

-- Settlement status of each successful collection, estimated FIFO per wallet:
-- collections are covered in order of success by the amounts PawaPay settled from the same wallet.
-- PawaPay settles wallets, not transactions; the FIFO rule is an assumption to confirm (docs/pawapay-open-questions.md).
create view payment_settlement_view as
with collected as (
    select p.id                                                     as intent_id,
           a.provider_account_id,
           p.currency,
           p.succeeded_at,
           p.captured_minor - p.refunded_minor - coalesce(p.actual_fee_minor, 0) as net_minor,
           sum(p.captured_minor - p.refunded_minor - coalesce(p.actual_fee_minor, 0))
           over (partition by a.provider_account_id, p.currency order by p.succeeded_at, p.id) as cumulative_net
    from payment_intent p
             join payment_attempt a on a.intent_id = p.id and a.status = 'SUCCEEDED'
    where p.succeeded_at is not null
),
     settled as (
         select s.id as settlement_id, s.provider_account_id, s.wallet_currency as currency, s.settlement_date,
                sum(s.wallet_amount_minor) over (partition by s.provider_account_id, s.wallet_currency
                    order by s.settlement_date, s.id) as cumulative_settled
         from settlement s
         where s.status = 'COMPLETED'
     )
select c.intent_id,
       c.provider_account_id,
       c.currency,
       c.net_minor,
       c.succeeded_at,
       (c.succeeded_at + make_interval(days => pa.settlement_delay_days))::date as expected_settlement_date,
       cover.settlement_id,
       cover.settlement_date
from collected c
         join provider_account pa on pa.id = c.provider_account_id
         left join lateral (
    select st.settlement_id, st.settlement_date
    from settled st
    where st.provider_account_id = c.provider_account_id
      and st.currency = c.currency
      and st.cumulative_settled >= c.cumulative_net
    order by st.cumulative_settled
    limit 1
    ) cover on true;
