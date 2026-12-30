-- GU Pay V4: transactional outbox of application events and their signed webhook deliveries.

-- Written in the same transaction as the state change it announces. Payload is the exact JSON body sent.
create table app_event (
                           id           uuid primary key,
                           tenant_id    uuid         not null references tenant (id),
                           type         varchar(60)  not null check (type ~ '^[a-z_]+\.[a-z_]+$'),
                           subject_type varchar(20)  not null check (subject_type in ('PAYMENT', 'REFUND')),
                           subject_id   uuid         not null,
                           payload      text         not null,
                           created_at   timestamptz  not null
);
create index app_event_subject_ix on app_event (subject_type, subject_id);
create index app_event_created_ix on app_event (created_at desc);
create trigger app_event_immutable before update or delete on app_event for each row execute function gp_forbid_change();

create table webhook_delivery (
                                  id               uuid primary key,
                                  event_id         uuid         not null references app_event (id),
                                  endpoint_id      uuid         not null references webhook_endpoint (id),
                                  status           varchar(12)  not null check (status in ('PENDING', 'DELIVERED', 'FAILED')),
                                  attempt_count    integer      not null default 0,
                                  next_attempt_at  timestamptz,
                                  lease_until      timestamptz,
                                  last_status_code integer,
                                  last_error       varchar(300),
                                  delivered_at     timestamptz,
                                  created_at       timestamptz  not null,
                                  updated_at       timestamptz  not null,
                                  version          integer      not null default 0,
                                  unique (event_id, endpoint_id),
                                  check (status <> 'PENDING' or next_attempt_at is not null),
                                  check ((status = 'DELIVERED') = (delivered_at is not null))
);
create index webhook_delivery_due_ix on webhook_delivery (next_attempt_at) where status = 'PENDING';
create index webhook_delivery_created_ix on webhook_delivery (created_at desc);
create trigger webhook_delivery_no_delete before delete on webhook_delivery for each row execute function gp_forbid_delete();

create table webhook_attempt (
                                 id               bigint generated always as identity primary key,
                                 delivery_id      uuid         not null references webhook_delivery (id),
                                 attempt_no       integer      not null,
                                 started_at       timestamptz  not null,
                                 duration_ms      integer      not null,
                                 outcome          varchar(20)  not null check (outcome in ('SUCCESS', 'HTTP_ERROR', 'NETWORK_ERROR', 'BLOCKED')),
                                 status_code      integer,
                                 response_excerpt varchar(500),
                                 error            varchar(300),
                                 triggered_by     varchar(120) not null,           -- "system" or the admin who replayed it
                                 replay_reason    varchar(300)
);
create index webhook_attempt_delivery_ix on webhook_attempt (delivery_id, id);
create trigger webhook_attempt_immutable before update or delete on webhook_attempt for each row execute function gp_forbid_change();
