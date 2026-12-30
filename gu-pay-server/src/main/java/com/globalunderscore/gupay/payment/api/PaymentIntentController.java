package com.globalunderscore.gupay.payment.api;

import java.util.UUID;

import com.globalunderscore.gupay.payment.PaymentIntentService;
import com.globalunderscore.gupay.refund.RefundService;
import com.globalunderscore.gupay.security.Actors;
import com.globalunderscore.gupay.security.ApiClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Application API: payment intents and refunds. Authentication: API key; scopes checked per operation. */
@RestController
public class PaymentIntentController {

    private final PaymentIntentService payments;
    private final RefundService refunds;

    public PaymentIntentController(PaymentIntentService payments, RefundService refunds) {
        this.payments = payments;
        this.refunds = refunds;
    }

    /** 201 when created, 200 for an idempotent replay of the same request. */
    @PostMapping("/v1/payment-intents")
    public ResponseEntity<PaymentApi.PaymentIntentView> create(@RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                               @RequestBody PaymentApi.CreatePaymentIntent request) {
        ApiClient client = Actors.application();
        Actors.requireScope(client, "payments:write");
        PaymentIntentService.Created created = payments.create(client, request, key);
        return ResponseEntity.status(created.replay() ? HttpStatus.OK : HttpStatus.CREATED).body(created.view());
    }

    @GetMapping("/v1/payment-intents/{id}")
    public PaymentApi.PaymentIntentView get(@PathVariable UUID id) {
        ApiClient client = Actors.application();
        Actors.requireScope(client, "payments:read");
        return payments.get(client, id);
    }

    /** Every intent of the application for one invoice/order reference, newest first. */
    @GetMapping("/v1/payment-intents")
    public PaymentApi.PaymentList byReference(@RequestParam String externalReference) {
        ApiClient client = Actors.application();
        Actors.requireScope(client, "payments:read");
        return new PaymentApi.PaymentList(payments.findByReference(client, externalReference));
    }

    @PostMapping("/v1/refunds")
    public ResponseEntity<PaymentApi.RefundView> refund(@RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                        @RequestBody PaymentApi.CreateRefund request) {
        ApiClient client = Actors.application();
        Actors.requireScope(client, "refunds:write");
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(refunds.requestFromApplication(client, request, key));
    }

    @GetMapping("/v1/refunds/{id}")
    public PaymentApi.RefundView getRefund(@PathVariable UUID id) {
        ApiClient client = Actors.application();
        Actors.requireScope(client, "refunds:read");
        return refunds.get(id, client.tenantId());
    }
}
