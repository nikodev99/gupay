# GU Pay

Global Underscore's central payment service. FMS, EduSysPro, the GU website and future GU products ask GU Pay to
collect a payment; GU Pay hosts the checkout page, talks to the provider (PawaPay for MTN MoMo / Airtel Money in
Congo-Brazzaville), confirms the result with the provider, keeps a double-entry ledger, reconciles, and notifies the
application with a signed webhook. The application keeps its invoice or order and performs its own business action
(activate a subscription, issue a licence).

**Phase 1 (this version): GU-owned collections only** — Flow A of the specification. Client collections (Flow B),
client payouts (Flow C) and Stripe cards (phase 4) are modelled (flows, capabilities, ledger account types, provider
enum) but **not implemented and refused** until PawaPay's written approval and the legal review exist
(see `docs/pawapay-open-questions.md`).

## Repository

```
gu-pay/
├── pom.xml                  parent (modules below)
├── gu-pay-client/           Java 17, no dependency — for the applications: webhook verifier, models, HTTP client
├── gu-pay-server/           Java 25, Spring Boot 4.2, PostgreSQL, Flyway, JPA, JobRunr 9.1, Spring Security
├── checkout/                React 19 + Vite 8 + TypeScript SPA: pay.globalunderscore.com/checkout/{token}
├── deploy/                  reverse-proxy example (nginx)
└── docs/                    ADR, integration guide, admin API, PawaPay open questions
```

## Run locally (no Docker)

1. PostgreSQL on the laptop: `createuser -P gupay` (password `gupay`), `createdb -O gupay gupay`.
2. Install the client library: `mvn -pl gu-pay-client install`.
3. Server: run `GuPayApplication` (profile `dev` by default) or `mvn -pl gu-pay-server spring-boot:run`.
   Port 8090. Flyway creates the schema; JobRunr creates its tables in schema `jobrunr`.
   The first start creates development data and **prints once** the FMS API key and webhook secret.
4. Checkout: `cd checkout && pnpm install && pnpm dev` → http://localhost:5174 (proxies `/checkout-api` to 8090).
5. JobRunr dashboard (dev only): http://localhost:8000/dashboard.

### Try a payment (PawaPay sandbox)

1. Set `GUPAY_PAWAPAY_SANDBOX_TOKEN` in the run configuration of `GuPayApplication` and start it. The log says
   `PawaPay sandbox CONNECTED`. Without the token, payments go to the simulator. This is decided at every start.
2. Start the checkout, then open http://localhost:8090/dev/pay (`?amount=5000` for another amount; dev profile only).
3. Pay with a sandbox number (https://docs.pawapay.io/v2/docs/test_numbers): `06 345 67 89` MTN or `05 345 67 89`
   Airtel succeed; `06 345 60 49` MTN fails (insufficient balance).

### The same through the application API

```bash
curl -s -X POST localhost:8090/v1/payment-intents \
  -H "Authorization: Bearer $FMS_KEY" -H "Idempotency-Key: invoice-FMS-2026-000001" -H "Content-Type: application/json" \
  -d '{"merchant":"gu","purpose":"GU_SUBSCRIPTION","externalReference":"FMS-2026-000001","amountMinor":15000,
       "currency":"XAF","country":"COG","description":"Abonnement FMS Standard","customer":{"reference":"org-42"},
       "returnUrl":"http://localhost:5173/abonnement"}'
```

Open the returned `checkoutUrl`. With the simulator (no token), numbers ending in **99** → payer refuses, **98** → insufficient balance,
**97** → stays in provider reconciliation, anything else → succeeds after `gupay.simulator.complete-after` (8 s).
The `payment.succeeded` webhook goes to http://localhost:8080/api/gu-pay/events (fms-server).

Admin token in dev:

```bash
curl -s -X POST localhost:8090/dev/admin-token -H 'Content-Type: application/json' \
  -d '{"subject":"alice","name":"Alice","roles":["FINANCE"]}'
```

## Production configuration (environment)

| Variable | Purpose |
|---|---|
| `GUPAY_ENVIRONMENT` | `SANDBOX` or `PRODUCTION`: only provider accounts of this environment are used |
| `GUPAY_PUBLIC_BASE_URL` | `https://pay.globalunderscore.com` |
| `GUPAY_DB_URL`, `GUPAY_DB_USER`, `GUPAY_DB_PASSWORD` | PostgreSQL |
| `GUPAY_HASHING_KEY` | 32+ random characters: HMAC of API keys, checkout tokens, phone search |
| `GUPAY_ENCRYPTION_KEY_1` | base64 of 32 random bytes: AES-GCM at rest (phones, webhook secrets, callbacks). Rotation: add key 2, set `gupay.security.active-encryption-key: 2`, keep key 1 loaded |
| `GUPAY_ADMIN_ISSUER_URI`, `GUPAY_ADMIN_AUDIENCE`, `GUPAY_ADMIN_ROLES_CLAIM`, `GUPAY_ADMIN_ROLE_PREFIX` | Identity provider of the GU Admin Console |
| `GUPAY_PAWAPAY_PRODUCTION_TOKEN` / `GUPAY_PAWAPAY_SANDBOX_TOKEN` | PawaPay API tokens, referenced by `credential_ref` of provider accounts |
| `GUPAY_PAWAPAY_CALLBACK_URL` | exactly the callback URL configured in the PawaPay dashboard |

The server refuses to start outside `dev` with the simulator on, a dev JWT secret, MFA off, unsigned PawaPay
callbacks allowed, insecure webhook targets or a non-https public URL (`StartupGuard`).

## What was verified, and what was not

Built in an environment without access to Maven Central, so:

- **Not compiled against Spring Boot 4.2, Hibernate, Spring Security 7, JobRunr 9.1 or POI.** The 140 server classes
  compile (`javac --release 21 -Xlint:all`, no warning) against hand-written stand-ins of those APIs. Hibernate
  mapping validation, JPQL parsing and Spring wiring happen for the first time when you start the server.
- Server domain rules: **29 unit tests** run on the real JDK (state machines, money, ledger postings, PawaPay RFC 9421
  signature verification with generated P-256 keys, statement matching, SSRF policy, encryption, phone numbers).
- Schema: Flyway V1–V5 applied on **PostgreSQL 16**; **24 behaviour checks** (one live intent per invoice, no two live
  tries, balanced/immutable ledger at commit, four-eyes refunds, FIFO settlement view...). Every JPA mapping
  (372 columns) checked against the real tables.
- Client: 2 tests; the server's signer and the client's verifier checked together.
- Checkout: strict type-check, production build, 8 unit tests, every state checked in Chrome at 390 px against a mock.
- **PawaPay: never called.** Contracts follow docs.pawapay.io/v2 as read on 23/12/2026. Signature verification was
  tested with keys generated the way the guide describes, not with PawaPay's real keys: test in the sandbox first.
