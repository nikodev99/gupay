# Integrating an application with GU Pay

For FMS, EduSysPro, the GU website and any GU product that sells something **of Global Underscore** (phase 1).
The application keeps its invoice or order; GU Pay collects and tells the application, once, with a signed event.

```mermaid
sequenceDiagram
    autonumber
    participant App as Application (FMS, EduSysPro, website)
    participant GP as GU Pay
    participant PP as PawaPay
    actor Payer

    Note over App: Create invoice / order
    App->>+GP: POST /v1/payment-intents
    Note right of GP: Checks app, merchant, flow
    GP-->>-App: checkoutUrl
    App-->>Payer: Redirect to checkoutUrl
    Payer->>GP: Chooses MTN / Airtel, enters phone
    GP->>+PP: POST /v2/deposits
    PP->>Payer: PIN prompt on the phone
    Payer->>PP: Approves with PIN
    PP-->>-GP: Callback (a hint, not proof)
    GP->>+PP: GET /v2/deposits/{id}
    PP-->>-GP: COMPLETED
    Note over GP: Ledger + outbox in one transaction
    GP->>App: payment.succeeded webhook (HMAC-signed)
    Note over App: Verify signature, match invoice, record once,<br/>then activate / fulfil
    GP-->>Payer: "Paiement confirmé" page
    Payer->>App: Back to returnUrl (proves nothing)
```

**Never activate on the return URL.** The payer coming back proves nothing. Only a verified `payment.succeeded`
event (or `GET /v1/payment-intents/{id}` answering `SUCCEEDED`) does.

## 1. What GU Pay gives you

From a GU administrator (admin console):

| Item | Where it goes |
|---|---|
| Application code (`fms`, `edusyspro`, `gu-website`) and the merchant/purpose it may use (`gu` / `GU_SUBSCRIPTION`) | — |
| API key `gup_…` (shown once) with scopes `payments:write payments:read` (+ `refunds:*` if needed) | server secret, e.g. `GUPAY_API_KEY`; never in a browser or mobile app |
| Webhook endpoint URL registered by GU (https, under globalunderscore.com) | your server route |
| Webhook signing secret `gpwhsec_…` (shown once; during a rotation you get a new one and the old one keeps working for 24 h) | server secret, e.g. `GUPAY_WEBHOOK_SECRETS=new,old` |
| Return origins (e.g. `https://fms.globalunderscore.com`) | `returnUrl` / `cancelUrl` must start with one of them |

Add the library (Java 17, no dependency):

```xml
<dependency>
    <groupId>com.globalunderscore</groupId>
    <artifactId>gu-pay-client</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

## 2. Creating a payment

```java
// Jackson 3 (Spring Boot 4) — any JSON library works
JsonCodec codec = new JsonCodec() {
    public String write(Object o) { return jsonMapper.writeValueAsString(o); }
    public <T> T read(String s, Class<T> t) { return jsonMapper.readValue(s, t); }
};
GuPayClient guPay = new GuPayClient(URI.create("https://pay.globalunderscore.com"), System.getenv("GUPAY_API_KEY"), codec);

Invoice invoice = billing.issueNewSubscription(subscriber, PlanCode.of("STANDARD"), BillingCycle.MONTHLY, actor);
GuPayModels.PaymentIntent intent = guPay.createPaymentIntent(new GuPayModels.CreatePaymentIntent(
        "gu", GuPayModels.PURPOSE_SUBSCRIPTION, invoice.number(),           // e.g. FMS-2026-000042
        invoice.amount().amountMinor(), invoice.amount().currency(), "COG",
        "Abonnement FMS Standard — mensuel",
        new GuPayModels.Customer(organisationId.toString(), organisationName, null),
        30, "https://fms.globalunderscore.com/abonnement/retour", "https://fms.globalunderscore.com/abonnement",
        Map.of("invoiceId", invoice.id().toString(), "plan", "STANDARD")),
    "invoice-" + invoice.id());                                           // same key on every retry
return redirect(intent.checkoutUrl());
```

Rules:

- `amountMinor` is an integer in minor units (XAF has none: 15 000 FCFA → `15000`).
- **Idempotency-Key** is mandatory: same key + same body → the same intent (200); same key + another body → 422
  `idempotency_key_reused`. After a network error or 5xx, retry with the **same** key.
- One live intent per invoice: a second create for the same `externalReference` while one is open or paid →
  409 `payment_already_open` with `existingPaymentId`. Reuse it (`GET /v1/payment-intents/{id}` returns the same
  `checkoutUrl` while it is payable). After `FAILED`, `EXPIRED` or `CANCELLED` a new intent may be created.
- `metadata`: at most 10 short entries, **no personal data**.
- Only `merchant`/`purpose` pairs granted to your application work (403 `merchant_not_allowed`); `CLIENT_CHECKOUT`
  is refused in this version (422 `flow_not_enabled`).

## 3. Receiving events

```java
@PostMapping("/api/gu-pay/events")
public ResponseEntity<Void> guPayEvent(@RequestBody byte[] body,                       // raw bytes, not a DTO
                                       @RequestHeader("GU-Pay-Signature") String signature,
                                       @RequestHeader("GU-Pay-Event-Id") String eventId) {
    try {
        verifier.verify(signature, eventId, body);                                      // GuPayWebhookVerifier(secrets)
    } catch (GuPayWebhookException e) {
        return ResponseEntity.status(401).build();
    }
    JsonNode event = jsonMapper.readTree(body);
    if (GuPayModels.EVENT_PAYMENT_SUCCEEDED.equals(event.path("type").asString())) {
        var data = jsonMapper.treeToValue(event.path("data"), GuPayModels.PaymentData.class);
        Invoice invoice = billing.findInvoice(UUID.fromString(data.metadata().get("invoiceId"))).orElseThrow();
        if (!invoice.number().equals(data.externalReference()) || invoice.amount().amountMinor() != data.amountMinor()
                || !invoice.amount().currency().equals(data.currency())) {
            log.error("GU Pay event {} does not match invoice {}", eventId, invoice.number());
            return ResponseEntity.status(422).build();                                  // GU Pay retries; investigate
        }
        billing.recordPayment(invoice.id(), invoice.amount(), "GU_PAY_" + data.providerMethod(),
                "gupay:" + data.paymentId(), data.succeededAt(), Actor.provider("gu-pay"));   // idempotent
    }
    return ResponseEntity.ok().build();                                                 // any 2xx = delivered
}
```

- **At-least-once**: the same event can arrive twice (retries, admin replay). gu-subscription's `recordPayment` is
  idempotent on the provider reference (`gupay:<paymentId>`): a duplicate changes nothing. Other applications must be
  idempotent the same way (event id or payment id already processed → answer 200).
- Answer **2xx within 15 s**. Anything else is retried: 30 s, 2 min, 10 min, 30 min, 1 h, 2 h, 4 h, 8 h, 12 h, 24 h,
  24 h (±20 %), then the delivery is FAILED and GU finance is alerted (CRITICAL exception).
- Missed webhook (your server was down for days): `GET /v1/payment-intents?externalReference=...` gives the status.
  A periodic check of invoices waiting for payment for more than 30 minutes is a good safety net.

| Event | `data` | Typical action |
|---|---|---|
| `payment.succeeded` | PaymentData, status SUCCEEDED | record payment once, activate / fulfil |
| `payment.failed` | PaymentData, `failureCode` | show "payment failed", offer to pay again |
| `payment.expired` | PaymentData | invoice stays open; a new intent can be created |
| `payment.cancelled` | PaymentData | payer cancelled on the checkout |
| `refund.succeeded` / `refund.failed` | RefundData (`paymentStatus` PARTIALLY_REFUNDED / REFUNDED...) | record the refund in your books |

Payment statuses: `CREATED → (REQUIRES_CUSTOMER_ACTION | PENDING) → SUCCEEDED | FAILED | EXPIRED | CANCELLED`, then
`REFUND_PENDING`, `PARTIALLY_REFUNDED`, `REFUNDED`. Final statuses never change back.

## 4. Software sales (GU website)

Same flow with `purpose: GU_SOFTWARE_PURCHASE` and the order number as `externalReference`. On `payment.succeeded` the
website marks the order paid, creates the licence/access key and a **personal, expiring** download link. GU Pay never
issues licences and never hosts downloads.

## 5. Refunds (optional, scope `refunds:write`)

`POST /v1/refunds {paymentId, amountMinor?, reason}` with an Idempotency-Key → 202. With the GU merchant's default
policy, a GU finance person approves it in the admin console first (four eyes). The result arrives as
`refund.succeeded` / `refund.failed`.

## 6. Errors (RFC 9457, field `code`)

| HTTP | `code` | Meaning |
|---|---|---|
| 400 | `idempotency_key_required`, `malformed_request` | fix the request |
| 401 | — | missing, wrong, revoked or expired API key |
| 403 | `insufficient_scope`, `merchant_not_allowed` | ask GU |
| 404 | `not_found` | not yours or does not exist |
| 409 | `payment_already_open` (+ `existingPaymentId`), `payment_not_refundable`, `concurrent_modification` | reuse / reload |
| 422 | `validation_failed` (+ `errors[]`), `idempotency_key_reused`, `flow_not_enabled`, `no_payment_method`, `amount_exceeds_refundable` (+ `refundableMinor`) | fix the request |
| 429 | `too_many_requests` | slow down |
| 5xx | — | retry later with the same Idempotency-Key |

## 7. FMS specifically

fms-server already routes checkout through `CheckoutGateway` (ADR SaaS-002 #13). The GU Pay version is a new
`GuPayCheckoutGateway` (returns `REDIRECT` with `intent.checkoutUrl()`) plus the event controller above. The simulated
gateway stays for `dev` without GU Pay. Automatic payment after the trial needs a provider pre-authorisation that is
not available today (open question 8).
