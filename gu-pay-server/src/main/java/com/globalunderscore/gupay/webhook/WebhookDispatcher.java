package com.globalunderscore.gupay.webhook;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.globalunderscore.gupay.platform.Backoff;
import com.globalunderscore.gupay.reconciliation.ExceptionType;
import com.globalunderscore.gupay.webhook.WebhookAttemptEntity.Outcome;
import com.globalunderscore.gupay.audit.AdminAudit;
import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.reconciliation.ExceptionRecorder;
import com.globalunderscore.gupay.security.AdminActor;
import com.globalunderscore.gupay.tenant.WebhookEndpointEntity;
import com.globalunderscore.gupay.tenant.WebhookEndpointRepository;
import com.globalunderscore.gupay.tenant.WebhookSecretEntity;
import com.globalunderscore.gupay.tenant.WebhookSecretRepository;
import org.jobrunr.jobs.annotations.Job;
import org.jobrunr.jobs.annotations.Recurring;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Delivers application webhooks. Each attempt: claim the delivery under a row lock (short transaction), send outside
 * any transaction, record the result (short transaction). Retries follow {@link Backoff#webhookDelay}; after the last
 * one the delivery is FAILED and a CRITICAL exception is opened (the application missed a final payment status).
 */
@Service
public class WebhookDispatcher {

    private static final Duration LEASE = Duration.ofMinutes(2);

    private record Prepared(UUID deliveryId, int attemptNo, UUID eventId, String url, String payload, List<String> secrets,
                            UUID tenantId) {
    }

    private final WebhookDeliveryRepository deliveries;
    private final WebhookAttemptRepository attempts;
    private final AppEventRepository events;
    private final WebhookEndpointRepository endpoints;
    private final WebhookSecretRepository secrets;
    private final SecretCipher cipher;
    private final WebhookSender sender;
    private final ExceptionRecorder exceptions;
    private final AdminAudit audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    public WebhookDispatcher(WebhookDeliveryRepository deliveries, WebhookAttemptRepository attempts, AppEventRepository events,
                             WebhookEndpointRepository endpoints, WebhookSecretRepository secrets, SecretCipher cipher,
                             WebhookSender sender, ExceptionRecorder exceptions, AdminAudit audit, TransactionTemplate tx,
                             Clock clock) {
        this.deliveries = deliveries;
        this.attempts = attempts;
        this.events = events;
        this.endpoints = endpoints;
        this.secrets = secrets;
        this.cipher = cipher;
        this.sender = sender;
        this.exceptions = exceptions;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
    }

    @Job(name = "Webhook delivery %0", retries = 0)
    public void deliver(UUID deliveryId) {
        attempt(deliveryId, "system", null);
    }

    @Recurring(id = "webhook-retries", interval = "PT30S")
    @Job(name = "Webhook retries and lost deliveries")
    public void sweep() {
        for (UUID id : deliveries.findDueIds(clock.instant(), PageRequest.of(0, 50))) {
            attempt(id, "system", null);
        }
    }

    /** Admin replay: sends again now (the application must process events idempotently). */
    public void replay(AdminActor actor, UUID deliveryId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw ApiException.unprocessable("reason_required", "A reason is required to replay a delivery");
        }
        tx.executeWithoutResult(s -> {
            WebhookDeliveryEntity d = deliveries.lockById(deliveryId).orElseThrow(() -> ApiException.notFound("Delivery"));
            d.reopen(clock.instant());
            audit.record(actor, "WEBHOOK_REPLAY", "WEBHOOK_DELIVERY", deliveryId, reason, Map.of("previousStatus", d.getStatus().name()));
        });
        attempt(deliveryId, actor.ref(), reason);
    }

    void attempt(UUID deliveryId, String triggeredBy, String replayReason) {
        Prepared p = tx.execute(s -> prepare(deliveryId));
        if (p == null) {
            return;
        }
        long timestamp = clock.instant().getEpochSecond();
        Map<String, String> headers = Map.of(
                WebhookSigner.HEADER_EVENT_ID, p.eventId().toString(),
                WebhookSigner.HEADER_DELIVERY_ID, p.deliveryId().toString(),
                WebhookSigner.HEADER_SIGNATURE, WebhookSigner.signatureHeader(p.secrets(), timestamp, p.eventId().toString(), p.payload()));
        Instant started = clock.instant();
        WebhookSender.Result result = p.secrets().isEmpty()
                ? new WebhookSender.Result(WebhookAttemptEntity.Outcome.BLOCKED, null, null, "no signing secret", 0)
                : sender.send(p.url(), p.payload(), headers);
        tx.executeWithoutResult(s -> record(p, result, started, triggeredBy, replayReason));
    }

    private Prepared prepare(UUID deliveryId) {
        Instant now = clock.instant();
        WebhookDeliveryEntity d = deliveries.lockById(deliveryId).orElse(null);
        if (d == null || !d.claim(now, LEASE)) {
            return null;
        }
        AppEventEntity event = events.findById(d.getEventId()).orElseThrow();
        WebhookEndpointEntity endpoint = endpoints.findById(d.getEndpointId()).orElseThrow();
        List<String> keys = secrets.findByEndpointIdOrderBySecretNoDesc(endpoint.getId()).stream()
                .filter(sec -> sec.signsAt(now)).map(WebhookSecretEntity::getSecretCipher).map(cipher::decrypt).toList();
        return new Prepared(d.getId(), d.getAttemptCount(), event.getId(), endpoint.getUrl(), event.getPayload(), keys,
                event.getTenantId());
    }

    private void record(Prepared p, WebhookSender.Result r, Instant started, String triggeredBy, String replayReason) {
        Instant now = clock.instant();
        WebhookDeliveryEntity d = deliveries.lockById(p.deliveryId()).orElseThrow();
        attempts.save(new WebhookAttemptEntity(d.getId(), p.attemptNo(), started, r.durationMs(), r.outcome(), r.statusCode(),
                r.excerpt(), r.error(), triggeredBy, replayReason));
        if (r.outcome() == Outcome.SUCCESS) {
            d.delivered(r.statusCode(), now);
            return;
        }
        Instant next = Backoff.webhookDelay(p.attemptNo() + 1).map(now::plus).orElse(null);
        d.failedAttempt(r.statusCode(), r.error(), next, now);
        if (next == null) {
            exceptions.raise(ExceptionType.WEBHOOK_DELIVERY_FAILED, "webhook:" + d.getId(), null,
                    ExceptionRecorder.Refs.none(), null, null, null,
                    "Delivery " + d.getId() + " of event " + p.eventId() + " failed after " + p.attemptNo() + " attempts: " + r.error());
        }
    }
}
