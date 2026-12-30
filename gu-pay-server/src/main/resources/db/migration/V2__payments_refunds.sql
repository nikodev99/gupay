-- GU Pay V2: payment intents, provider attempts, status history, provider callbacks, refunds, manual resolutions.

-- The calling application owns the invoice/order; GU Pay only keeps its reference.
create table payment_intent (
                                id                    uuid primary key,
                                tenant_id             uuid         not null references tenant (id),
                                merchant_id           uuid         not null references merchant (id),
                                purpose               varchar(30)  not null check (purpose in ('GU_SUBSCRIPTION', 'GU_SOFTWARE_PURCHASE', 'CLIENT_CHECKOUT')),
                                flow                  varchar(30)  not null check (flow in ('GU_COLLECTION', 'CLIENT_COLLECTION')),
                                external_reference    varchar(100) not null,
                                amount_minor          bigint       not null check (amount_minor > 0),
                                currency              char(3)      not null check (currency ~ '^[A-Z]{3}$'),
                                country               char(3)      not null check (country ~ '^[A-Z]{3}$'),
                                description           varchar(140) not null,
                                customer_reference    varchar(100) not null,
                                customer_name         varchar(120),
                                customer_phone_cipher text,
                                metadata              jsonb        not null default '{}'::jsonb,
                                return_url            varchar(500),
                                cancel_url            varchar(500),
                                status                varchar(30)  not null check (status in ('CREATED', 'REQUIRES_CUSTOMER_ACTION', 'PENDING', 'SUCCEEDED',
                                                                                              'FAILED', 'EXPIRED', 'CANCELLED', 'REFUND_PENDING',
                                                                                              'PARTIALLY_REFUNDED', 'REFUNDED')),
                                checkout_token_hash   varchar(64)  not null unique,       -- lookup (HMAC)
                                checkout_token_cipher text         not null,              -- encrypted, to return the same link on an idempotent replay
                                attempt_count         integer      not null default 0 check (attempt_count >= 0),
                                max_attempts          integer      not null check (max_attempts between 1 and 20),
                                captured_minor        bigint       not null default 0,
                                refunded_minor        bigint       not null default 0 check (refunded_minor >= 0),
                                expected_fee_minor    bigint       check (expected_fee_minor >= 0),
                                actual_fee_minor      bigint       check (actual_fee_minor >= 0),
                                idempotency_key       varchar(100) not null,
                                request_hash          varchar(64)  not null,
                                created_at            timestamptz  not null,
                                expires_at            timestamptz  not null,
                                succeeded_at          timestamptz,
                                finalised_at          timestamptz,
                                updated_at            timestamptz  not null,
                                version               integer      not null default 0,
                                unique (tenant_id, idempotency_key),
                                check (captured_minor in (0, amount_minor)),
                                check (refunded_minor <= captured_minor),
                                check ((status in ('SUCCEEDED', 'REFUND_PENDING', 'PARTIALLY_REFUNDED', 'REFUNDED')) = (succeeded_at is not null)),
                                check (status <> 'REFUNDED' or refunded_minor = captured_minor)
);
-- One live intent per invoice/order: an invoice can never be paid twice through GU Pay.
-- A new intent for the same reference is possible only after FAILED, EXPIRED or CANCELLED.
create unique index payment_intent_open_reference_uq on payment_intent (tenant_id, merchant_id, external_reference)
    where status not in ('FAILED', 'EXPIRED', 'CANCELLED');
create index payment_intent_expiry_ix on payment_intent (expires_at) where status = 'CREATED';
create index payment_intent_created_ix on payment_intent (created_at desc);
create index payment_intent_reference_ix on payment_intent (external_reference);
create index payment_intent_customer_ix on payment_intent (customer_reference);
create trigger payment_intent_no_delete before delete on payment_intent for each row execute function gp_forbid_delete();

-- One try of the payer with one provider. A new try gets a new provider request id.
create table payment_attempt (
                                 id                      uuid primary key,
                                 intent_id               uuid         not null references payment_intent (id),
                                 attempt_no              integer      not null check (attempt_no > 0),
                                 provider_account_id     uuid         not null references provider_account (id),
                                 provider                varchar(20)  not null,
                                 method                  varchar(20)  not null check (method in ('MOBILE_MONEY', 'CARD')),
                                 provider_method         varchar(40)  not null,
                                 provider_request_id     uuid         not null unique,          -- PawaPay depositId
                                 provider_transaction_id varchar(120),
                                 phone_cipher            text,
                                 phone_hash              varchar(64),
                                 phone_masked            varchar(24),
                                 amount_minor            bigint       not null check (amount_minor > 0),
                                 currency                char(3)      not null,
                                 status                  varchar(30)  not null check (status in ('CREATED', 'SUBMITTED', 'PROCESSING', 'IN_RECONCILIATION',
                                                                                                 'UNKNOWN', 'NEEDS_ATTENTION', 'SUCCEEDED', 'FAILED')),
                                 provider_status         varchar(40),
                                 failure_code            varchar(60),
                                 failure_message         varchar(300),
                                 created_at              timestamptz  not null,
                                 submitted_at            timestamptz,
                                 last_checked_at         timestamptz,
                                 next_check_at           timestamptz,
                                 check_count             integer      not null default 0,
                                 finalised_at            timestamptz,
                                 updated_at              timestamptz  not null,
                                 version                 integer      not null default 0,
                                 unique (intent_id, attempt_no),
                                 check ((status in ('SUCCEEDED', 'FAILED')) = (finalised_at is not null))
);
-- Never two live tries on one intent: no double charge.
create unique index payment_attempt_live_uq on payment_attempt (intent_id) where status not in ('SUCCEEDED', 'FAILED');
create unique index payment_attempt_provider_tx_uq on payment_attempt (provider, provider_transaction_id)
    where provider_transaction_id is not null;
create index payment_attempt_check_ix on payment_attempt (next_check_at) where status not in ('SUCCEEDED', 'FAILED');
create index payment_attempt_phone_ix on payment_attempt (phone_hash);
create index payment_attempt_finalised_ix on payment_attempt (finalised_at);
create trigger payment_attempt_no_delete before delete on payment_attempt for each row execute function gp_forbid_delete();

-- Every status change of an intent or an attempt, never modified.
create table payment_status_change (
                                       id          bigint generated always as identity primary key,
                                       intent_id   uuid         not null references payment_intent (id),
                                       attempt_id  uuid         references payment_attempt (id),
                                       from_status varchar(30),
                                       to_status   varchar(30)  not null,
                                       reason      varchar(300) not null,
                                       actor       varchar(120) not null,
                                       occurred_at timestamptz  not null
);
create index payment_status_change_intent_ix on payment_status_change (intent_id, id);
create trigger payment_status_change_immutable before update or delete on payment_status_change
    for each row execute function gp_forbid_change();

-- Raw provider callbacks (encrypted: they contain phone numbers). Kept for investigation, never modified.
create table provider_event (
                                id                  uuid primary key,
                                provider            varchar(20)  not null,
                                kind                varchar(20)  not null check (kind in ('DEPOSIT', 'REFUND', 'PAYOUT', 'STATEMENT', 'UNKNOWN')),
                                provider_request_id uuid,
                                signature_status    varchar(20)  not null check (signature_status in ('VALID', 'INVALID', 'NOT_SIGNED', 'NOT_REQUIRED')),
                                signature_detail    varchar(200),
                                body_cipher         text         not null,
                                body_sha256         varchar(64)  not null,
                                received_at         timestamptz  not null,
                                remote_address      varchar(45)
);
create index provider_event_request_ix on provider_event (provider_request_id);
create index provider_event_received_ix on provider_event (received_at desc);
create trigger provider_event_immutable before update or delete on provider_event for each row execute function gp_forbid_change();

-- A refund is its own transaction, linked to the collection it gives back.
create table refund (
                        id                      uuid primary key,
                        intent_id               uuid         not null references payment_intent (id),
                        attempt_id              uuid         not null references payment_attempt (id),
                        tenant_id               uuid         not null references tenant (id),
                        merchant_id             uuid         not null references merchant (id),
                        amount_minor            bigint       not null check (amount_minor > 0),
                        currency                char(3)      not null,
                        reason                  varchar(300) not null,
                        status                  varchar(30)  not null check (status in ('PENDING_APPROVAL', 'APPROVED', 'SUBMITTED', 'PROCESSING',
                                                                                        'IN_RECONCILIATION', 'UNKNOWN', 'MANUAL_REQUIRED',
                                                                                        'SUCCEEDED', 'FAILED', 'REJECTED')),
                        provider_request_id     uuid         not null unique,          -- PawaPay refundId
                        provider_transaction_id varchar(120),
                        provider_status         varchar(40),
                        failure_code            varchar(60),
                        failure_message         varchar(300),
                        manual                  boolean      not null default false,
                        manual_reference        varchar(200),
                        manual_evidence         varchar(500),
                        requested_by            varchar(120) not null,
                        requested_via           varchar(10)  not null check (requested_via in ('API', 'ADMIN')),
                        approved_by             varchar(120),
                        approved_at             timestamptz,
                        rejected_by             varchar(120),
                        rejection_reason        varchar(300),
                        idempotency_key         varchar(100),
                        request_hash            varchar(64),
                        created_at              timestamptz  not null,
                        submitted_at            timestamptz,
                        last_checked_at         timestamptz,
                        next_check_at           timestamptz,
                        check_count             integer      not null default 0,
                        finalised_at            timestamptz,
                        updated_at              timestamptz  not null,
                        version                 integer      not null default 0,
                        unique (tenant_id, idempotency_key),
                        check (approved_by is null or approved_by <> requested_by),        -- four eyes
                        check (not manual or (manual_reference is not null and manual_evidence is not null)),
                        check ((status in ('SUCCEEDED', 'FAILED', 'REJECTED')) = (finalised_at is not null))
);
create index refund_intent_ix on refund (intent_id);
create index refund_check_ix on refund (next_check_at) where status in ('SUBMITTED', 'PROCESSING', 'IN_RECONCILIATION', 'UNKNOWN');
create index refund_created_ix on refund (created_at desc);
create trigger refund_no_delete before delete on refund for each row execute function gp_forbid_delete();

-- Last resort for a try the provider cannot settle: maker-checker, reason and evidence required.
create table manual_resolution (
                                   id                      uuid primary key,
                                   attempt_id              uuid         not null references payment_attempt (id),
                                   target_status           varchar(20)  not null check (target_status in ('SUCCEEDED', 'FAILED')),
                                   provider_transaction_id varchar(120),
                                   reason                  varchar(500) not null,
                                   evidence_reference      varchar(500) not null,
                                   status                  varchar(20)  not null check (status in ('PENDING', 'APPLIED', 'REJECTED', 'SUPERSEDED')),
                                   requested_by            varchar(120) not null,
                                   requested_at            timestamptz  not null,
                                   decided_by              varchar(120),
                                   decided_at              timestamptz,
                                   decision_note           varchar(500),
                                   version                 integer      not null default 0,
                                   check (decided_by is null or decided_by <> requested_by),
                                   check (target_status <> 'SUCCEEDED' or provider_transaction_id is not null)
);
create unique index manual_resolution_pending_uq on manual_resolution (attempt_id) where status = 'PENDING';
create trigger manual_resolution_no_delete before delete on manual_resolution for each row execute function gp_forbid_delete();
