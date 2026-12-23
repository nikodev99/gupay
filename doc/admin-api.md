# GU Pay — administration API (for the GU Admin Console)

Base path `/admin/v1`. Authentication: bearer JWT from the GU Admin Console's identity provider, checked for issuer,
signature, expiry, audience (`GUPAY_ADMIN_AUDIENCE`) and a second factor in `amr`. Roles come from the configured
claim (default `roles`, prefix `gupay_`: `gupay_finance` → FINANCE). Every endpoint checks its role on the server.
Every write is in the admin audit log with the JWT subject, name, roles and client IP.

| Role | Can |
|---|---|
| SUPER_ADMIN | everything, including configuration, API keys, webhook secrets, approving manual resolutions |
| FINANCE | financial data, phone search, refunds (request, approve another person's, manual completion), reconciliation, statements, settlements, exports, manual resolution requests |
| SUPPORT | payments (phone masked), webhook deliveries, replay, "verify with provider" |
| AUDITOR | read-only: financial data, exports, audit log |

## Payments and refunds

| Method | Path | Role | Notes |
|---|---|---|---|
| GET | `/payments` | all | filters: `id, externalReference, customerReference, providerTransactionId, phone*, tenantId, merchantId, provider, status, currency, minAmountMinor, maxAmountMinor, from, to, page, size` (*FINANCE/SUPER_ADMIN, audited) |
| GET | `/payments/{id}` | all | attempts, status history, refunds, events + deliveries, provider callbacks (phones masked unless FINANCE/SUPER_ADMIN), ledger entries, settlement estimate, exceptions |
| POST | `/payments/{id}/verify` | SUPER_ADMIN, FINANCE, SUPPORT | asks the provider now and applies its answer |
| POST | `/attempts/{attemptId}/manual-resolutions` | SUPER_ADMIN, FINANCE | `{target: SUCCEEDED/FAILED, providerTransactionId, reason, evidence}` — only for a pending attempt |
| GET | `/manual-resolutions?status=PENDING` | all | |
| POST | `/manual-resolutions/{id}/approve` · `/reject` | SUPER_ADMIN (not the requester) | the provider is asked first: a final provider answer wins (SUPERSEDED) |
| GET | `/refunds?status=` | all | |
| POST | `/refunds` | SUPER_ADMIN, FINANCE | `{paymentId, amountMinor?, reason}` |
| POST | `/refunds/{id}/approve` · `/reject {reason}` | SUPER_ADMIN, FINANCE (not the requester) | |
| POST | `/refunds/{id}/manual-completion` | SUPER_ADMIN, FINANCE | `{externalReference, evidence}` for MANUAL_REQUIRED refunds |

## Configuration

| Method | Path | Role |
|---|---|---|
| GET/POST | `/merchants`, PUT `/merchants/{id}` | read: all · write: SUPER_ADMIN |
| GET/POST | `/merchants/{id}/provider-accounts`, PUT `/provider-accounts/{id}` | read: all · write: SUPER_ADMIN (`credentialRef` names a server secret; the secret itself never passes here) |
| GET/POST | `/merchants/{id}/capabilities`, PUT `/capabilities/{id}` | read: all · write: SUPER_ADMIN (`approvalReference` required; flows not implemented cannot be enabled) |
| GET/POST | `/provider-accounts/{id}/fee-rules` | read: SUPER_ADMIN, FINANCE, AUDITOR · write: SUPER_ADMIN |
| GET/POST | `/tenants`, PUT `/tenants/{id}` | read: all · write: SUPER_ADMIN |
| GET/POST | `/tenants/{id}/credentials` → `apiKey` shown once; POST `/credentials/{id}/revoke` | SUPER_ADMIN |
| GET/POST | `/tenants/{id}/webhook-endpoints` → `signingSecret` shown once | read: all · write: SUPER_ADMIN |
| POST | `/webhook-endpoints/{id}/rotate-secret` (old secret signs 24 h more) · `/disable` · `/enable` | SUPER_ADMIN |

## Operations

| Method | Path | Role |
|---|---|---|
| GET | `/overview?from&to&currency` | all — totals by status, refunds, pending attempts, open exceptions, failed deliveries, provider fees, settled amounts |
| GET | `/webhook-deliveries?status=`, `/webhook-deliveries/{id}/attempts` | all |
| POST | `/webhook-deliveries/{id}/replay {reason}` | SUPER_ADMIN, FINANCE, SUPPORT |
| GET/POST | `/reconciliation/runs` (`{providerAccountId, businessDate}`) | read: SUPER_ADMIN, FINANCE, AUDITOR · run: SUPER_ADMIN, FINANCE |
| GET | `/reconciliation/exceptions?status=OPEN` | all |
| POST | `/reconciliation/exceptions/{id}/resolve` · `/dismiss {note}` | SUPER_ADMIN, FINANCE |
| GET/POST | `/reconciliation/statements` (normalised lines) | read: SUPER_ADMIN, FINANCE, AUDITOR · import: SUPER_ADMIN, FINANCE |
| GET | `/settlements?from&to`, POST `/settlements/sync` | read: SUPER_ADMIN, FINANCE, AUDITOR · sync: SUPER_ADMIN, FINANCE |
| GET | `/ledger/accounts`, `/ledger/entries?from&to` | SUPER_ADMIN, FINANCE, AUDITOR |
| GET | `/provider-accounts/{id}/methods?country&currency` | all — what the provider enables right now |
| GET | `/provider-accounts/{id}/wallet-snapshots` | SUPER_ADMIN, FINANCE, AUDITOR |
| GET | `/exports/payments.{csv|xlsx}`, `/exports/refunds.{…}`, `/exports/exceptions.{…}` | SUPER_ADMIN, FINANCE, AUDITOR (audited, ≤ 100 000 rows) |
| GET | `/audit-log?from&to&targetType&targetId` | SUPER_ADMIN, AUDITOR |

Statement import body (until PawaPay's CSV columns are known):

```json
{ "providerAccountId": "…", "periodStart": "2026-12-01", "periodEnd": "2026-12-22", "sourceName": "statement-december.csv",
  "lines": [ { "operation": "COLLECTION", "providerRequestId": "8917c345-…", "providerTransactionId": "MP2612…",
               "amount": "15000", "fee": "300", "currency": "XAF", "occurredAt": "2026-12-22T09:14:00Z" } ] }
```

Not in this version: payouts screens (Flow C), merchant onboarding workflow for sub-merchants (Flow B), Stripe.

