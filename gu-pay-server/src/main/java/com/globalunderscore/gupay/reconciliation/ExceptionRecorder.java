package com.globalunderscore.gupay.reconciliation;

import java.time.Clock;
import java.util.UUID;

import com.globalunderscore.gupay.platform.Ids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens reconciliation exceptions in the caller's transaction (the problem and the state that revealed it commit
 * together). The same problem is opened once while it is open ({@code dedupKey}, unique index on OPEN rows).
 */
@Service
public class ExceptionRecorder {

    private static final Logger log = LoggerFactory.getLogger(ExceptionRecorder.class);

    public record Refs(UUID intentId, UUID attemptId, UUID refundId, String currency, UUID runId) {

        public static Refs none() {
            return new Refs(null, null, null, null, null);
        }

        public static Refs attempt(UUID intentId, UUID attemptId, String currency, UUID runId) {
            return new Refs(intentId, attemptId, null, currency, runId);
        }

        public static Refs refund(UUID intentId, UUID refundId, String currency, UUID runId) {
            return new Refs(intentId, null, refundId, currency, runId);
        }
    }

    private final ReconciliationExceptionRepository repository;
    private final Clock clock;

    public ExceptionRecorder(ReconciliationExceptionRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** @return true when a new exception was opened */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean raise(ExceptionType type, String dedupKey, UUID providerAccountId, Refs refs, String providerReference,
                         Long expectedMinor, Long actualMinor, String detail) {
        String key = type + ":" + dedupKey;
        if (repository.existsByDedupKeyAndStatus(key, ReconciliationExceptionEntity.Status.OPEN)) {
            return false;
        }
        repository.save(new ReconciliationExceptionEntity(Ids.next(), type, key, providerAccountId, refs.intentId(),
                refs.attemptId(), refs.refundId(), providerReference, expectedMinor, actualMinor, refs.currency(), detail,
                refs.runId(), clock.instant()));
        log.warn("reconciliation exception {} {}: {}", type, dedupKey, detail);
        return true;
    }
}
