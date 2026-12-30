package com.globalunderscore.gupay.audit;

import java.time.Clock;
import java.util.Map;

import com.globalunderscore.gupay.security.AdminActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Writes the admin audit trail in the transaction of the action, so an action and its trace commit together. */
@Service
public class AdminAudit {

    private final AdminAuditRepository repository;
    private final JsonMapper json;
    private final Clock clock;

    public AdminAudit(AdminAuditRepository repository, JsonMapper json, Clock clock) {
        this.repository = repository;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AdminActor actor, String action, String targetType, Object targetId, String reason, Map<String, ?> details) {
        repository.save(new AdminAuditEntity(actor.subject(), actor.name(), String.join(" ", actor.roles()), action, targetType,
                String.valueOf(targetId), reason, json.writeValueAsString(details == null ? Map.of() : details), actor.clientIp(),
                clock.instant()));
    }
}
