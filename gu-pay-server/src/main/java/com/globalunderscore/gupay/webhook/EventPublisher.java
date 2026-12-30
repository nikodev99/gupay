package com.globalunderscore.gupay.webhook;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.globalunderscore.gupay.platform.AfterCommit;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.tenant.WebhookEndpointEntity;
import com.globalunderscore.gupay.tenant.WebhookEndpointRepository;
import org.jobrunr.scheduling.JobScheduler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Transactional outbox: the event and one delivery per active endpoint are written in the caller's transaction; the
 * delivery jobs are created after commit (job id = delivery id, so creating it twice creates one job). A lost
 * enqueue (instance stopped right after commit) is picked up by the recurring sweep.
 */
@Service
public class EventPublisher {

    private final AppEventRepository events;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookEndpointRepository endpoints;
    private final JobScheduler jobs;
    private final JsonMapper json;
    private final Clock clock;

    public EventPublisher(AppEventRepository events, WebhookDeliveryRepository deliveries, WebhookEndpointRepository endpoints,
                          JobScheduler jobs, JsonMapper json, Clock clock) {
        this.events = events;
        this.deliveries = deliveries;
        this.endpoints = endpoints;
        this.jobs = jobs;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AppEventEntity publish(UUID tenantId, String tenantCode, String type, String subjectType, UUID subjectId, Object data) {
        Instant now = clock.instant();
        UUID id = Ids.next(now);
        String payload = json.writeValueAsString(new Events.Envelope(id, type, Events.API_VERSION, now, tenantCode, data));
        AppEventEntity event = events.save(new AppEventEntity(id, tenantId, type, subjectType, subjectId, payload, now));
        List<UUID> created = new ArrayList<>();
        for (WebhookEndpointEntity endpoint : endpoints.findByTenantIdAndStatus(tenantId, WebhookEndpointEntity.Status.ACTIVE)) {
            WebhookDeliveryEntity delivery = deliveries.save(new WebhookDeliveryEntity(Ids.next(now), id, endpoint.getId(), now));
            created.add(delivery.getId());
        }
        AfterCommit.run(() -> created.forEach(deliveryId ->
                jobs.<WebhookDispatcher>enqueue(deliveryId, dispatcher -> dispatcher.deliver(deliveryId))));
        return event;
    }
}
