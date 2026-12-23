# GU Pay — Phase 0: questions to settle before live traffic

Blocking assumptions of this version. None is answered by public documentation; each needs a written answer from
PawaPay, a lawyer or GU's finance. Live traffic must not start before items 1–6 are answered.

## PawaPay (written answers)

| # | Question | Why it blocks | Where the code depends on it |
|---|---|---|---|
| 1 | Is Global Underscore SAS (Brazzaville) eligible for a production account, and what is the activation process for Congo-Brazzaville? PawaPay's public fees page marks the Congo operators as needing Enterprise / additional launch | No account = no live payment | `provider_account` (PRODUCTION), `GUPAY_PAWAPAY_PRODUCTION_TOKEN` |
| 2 | Are `MTN_MOMO_COG` and `AIRTEL_COG` enabled for **deposits** and **refunds** on GU's account? Limits, currency (XAF), decimals | GU Pay offers only what the active configuration shows, but the capabilities must match the contract | `merchant_capability.approval_reference` must quote the answer |
| 3 | Fees per operation and operator, and how they appear (statement columns? per transaction?) | Ledger fees are posted only from statements; expected fees come from `fee_rule` | `fee_rule`, `POST /admin/v1/reconciliation/statements` |
| 4 | Settlement: schedule, destination bank in XAF, bank fee, whether a settlement takes the whole wallet balance | The per-payment settlement status is an **estimate** (FIFO coverage of collections by settled amounts) | `payment_settlement_view`, `provider_account.settlement_delay_days` |
| 5 | Statement CSV columns (`POST /v2/statements`) | Automatic statement import is not built; lines are imported in GU Pay's normalised JSON | `StatementImportService`; a CSV mapper can be added once the columns are known |
| 6 | Signed callbacks: enable "signed callbacks" in the dashboard; confirm the key id and that `Signature-Date` is covered | GU Pay refuses unsigned callbacks outside dev (a refused callback still only triggers a status check) | `gupay.pawapay.require-signed-callbacks` |
| 7 | Refund support on Congo operators; behaviour of partial refunds | Unsupported refunds go to MANUAL_REQUIRED (finance pays back outside GU Pay with evidence) | `RefundOrchestrator` |
| 8 | Does the customer still approve each payment on the phone for a later "automatic payment after the trial" (FMS billing consent)? Any pre-authorisation product? | Recurring collection without the payer is **not** possible with this version | FMS ADR SaaS-002 #12 |

## Before Flow B (collections for GU's SaaS clients, e.g. a school using EduSysPro)

PawaPay's merchant terms describe an intermediary / sub-merchant framework. Needed: written approval of GU as
intermediary, the sub-merchant onboarding and KYC/KYB file, which wallet receives each client's collections, how
client funds are segregated and settled, the reporting PawaPay expects from GU, and GU's own legal position on
collecting third-party funds in the Republic of the Congo (and CEMAC rules). Until then
`Flow.CLIENT_COLLECTION.isImplemented()` is false and every such request is refused.

## Before Flow C (FMS driver salaries and other client payouts)

A PawaPay payout debits funds held under a PawaPay merchant/wallet arrangement — it does **not** debit the client's own
MTN or Airtel wallet. To settle with PawaPay and a lawyer: how each client is funded and segregated, whether payouts can
be attributed to sub-merchants, limits, approval rules, failure and reversal handling. Debiting a client's own operator
wallet would be a different, direct-operator integration. Until then `Flow.CLIENT_PAYOUT.isImplemented()` is false.

## Stripe (phase 4)

Confirm that an eligible legal entity can open a Stripe account (a company incorporated only in the Republic of the
Congo is not assumed eligible). No Stripe adapter is built; the `STRIPE` provider value exists so configuration can be
prepared, and the registry answers `provider_unavailable` for it.

