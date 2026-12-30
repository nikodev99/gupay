package com.globalunderscore.gupay.provider.pawapay;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.merchant.ProviderAccountRepository;
import com.globalunderscore.gupay.payment.PaymentAttemptEntity;
import com.globalunderscore.gupay.payment.PaymentAttemptRepository;
import com.globalunderscore.gupay.payment.PaymentEnums;
import com.globalunderscore.gupay.payment.PaymentOrchestrator;
import com.globalunderscore.gupay.platform.Ids;
import com.globalunderscore.gupay.platform.RateLimiter;
import com.globalunderscore.gupay.platform.crypto.Digests;
import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.provider.ProviderEventEntity;
import com.globalunderscore.gupay.provider.ProviderEventEntity.*;
import com.globalunderscore.gupay.provider.ProviderEventRepository;
import com.globalunderscore.gupay.reconciliation.ExceptionRecorder;
import com.globalunderscore.gupay.reconciliation.ExceptionType;
import com.globalunderscore.gupay.refund.RefundEntity;
import com.globalunderscore.gupay.refund.RefundOrchestrator;
import com.globalunderscore.gupay.refund.RefundRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jobrunr.scheduling.JobScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.globalunderscore.gupay.provider.pawapay.PawaPayClient.text;

/**
 * PawaPay callbacks (deposits and refunds). A callback is only a hint: it is stored (encrypted), its signature
 * checked, and it triggers a status check through the API with GU Pay's own token. Nothing is decided from the
 * callback body, so a forged callback cannot change any state; an unsigned or invalid one is refused (401) and
 * reported. Callbacks are at-least-once and may come out of order: the status check makes that harmless.
 */
@RestController
public class PawaPayCallbackController {

    private static final Logger log = LoggerFactory.getLogger(PawaPayCallbackController.class);
    private static final int MAX_BODY = 64 * 1024;

    private final PawaPayKeys keys;
    private final PaymentAttemptRepository attempts;
    private final RefundRepository refunds;
    private final ProviderAccountRepository accounts;
    private final ProviderEventRepository providerEvents;
    private final ExceptionRecorder exceptions;
    private final SecretCipher cipher;
    private final RateLimiter rateLimiter;
    private final JobScheduler jobs;
    private final JsonMapper json;
    private final TransactionTemplate tx;
    private final GuPayProperties props;
    private final Clock clock;
    private final PawaPaySignatureVerifier verifier;

    @SuppressWarnings("java:S107")
    public PawaPayCallbackController(PawaPayKeys keys, PaymentAttemptRepository attempts, RefundRepository refunds,
                                     ProviderAccountRepository accounts, ProviderEventRepository providerEvents,
                                     ExceptionRecorder exceptions, SecretCipher cipher, RateLimiter rateLimiter, JobScheduler jobs,
                                     JsonMapper json, TransactionTemplate tx, GuPayProperties props, Clock clock) {
        this.keys = keys;
        this.attempts = attempts;
        this.refunds = refunds;
        this.accounts = accounts;
        this.providerEvents = providerEvents;
        this.exceptions = exceptions;
        this.cipher = cipher;
        this.rateLimiter = rateLimiter;
        this.jobs = jobs;
        this.json = json;
        this.tx = tx;
        this.props = props;
        this.clock = clock;
        this.verifier = new PawaPaySignatureVerifier(URI.create(props.pawapay().callbackUrl()), props.pawapay().signatureSkew());
    }

    @PostMapping("/v1/webhooks/providers/pawapay")
    public ResponseEntity<Void> receive(@RequestBody(required = false) byte[] body, HttpServletRequest request) {
        rateLimiter.check("pawapay-callback:" + request.getRemoteAddr(), 600, 60);
        if (body == null || body.length == 0 || body.length > MAX_BODY) {
            return ResponseEntity.badRequest().build();
        }
        JsonNode node;
        try {
            node = json.readTree(body);
        } catch (JacksonException e) {
            return ResponseEntity.badRequest().build();
        }
        Kind kind = node.has("depositId") ? Kind.DEPOSIT : node.has("refundId") ? Kind.REFUND : node.has("payoutId") ? Kind.PAYOUT
                : Kind.UNKNOWN;
        UUID requestId = uuid(text(node.path(kind == Kind.DEPOSIT ? "depositId" : kind == Kind.REFUND ? "refundId" : "payoutId")));
        Optional<PaymentAttemptEntity> attempt = kind == Kind.DEPOSIT && requestId != null
                ? tx.execute(_ -> attempts.findByProviderRequestId(requestId)) : Optional.empty();
        Optional<RefundEntity> refund = kind == Kind.REFUND && requestId != null
                ? tx.execute(_ -> refunds.findByProviderRequestId(requestId)) : Optional.empty();
        Optional<ProviderAccountEntity> account = tx.execute(_ -> attempt.map(PaymentAttemptEntity::getProviderAccountId)
                .or(() -> refund.flatMap(r -> attempts.findById(r.getAttemptId()).map(PaymentAttemptEntity::getProviderAccountId)))
                .flatMap(accounts::findById)
                .or(() -> accounts.findAll().stream().filter(a -> a.getProvider() == PaymentEnums.Provider.PAWAPAY
                        && a.getEnvironment().name().equals(props.environment())).findFirst()));

        PawaPaySignatureVerifier.Result signature = account.map(providerAccountEntity ->
                verifier.verify(request.getMethod(), headers(request), body, id -> keys.key(providerAccountEntity, id), clock.instant()))
                .orElseGet(() -> new PawaPaySignatureVerifier.Result(PawaPaySignatureVerifier.Outcome.INVALID, null, "no PawaPay account configured"));
        SignatureStatus status = switch (signature.outcome()) {
            case VALID -> SignatureStatus.VALID;
            case NOT_SIGNED -> props.pawapay().requireSignedCallbacks() ? SignatureStatus.NOT_SIGNED : SignatureStatus.NOT_REQUIRED;
            case INVALID, UNKNOWN_KEY -> SignatureStatus.INVALID;
        };
        UUID eventId = Ids.next();
        tx.executeWithoutResult(_ -> {
            providerEvents.save(new ProviderEventEntity(eventId, "PAWAPAY", kind, requestId, status, signature.detail(),
                    cipher.encrypt(new String(body, StandardCharsets.UTF_8)), Digests.sha256Hex(body), clock.instant(),
                    request.getRemoteAddr()));
            if (status == SignatureStatus.INVALID || status == SignatureStatus.NOT_SIGNED) {
                exceptions.raise(ExceptionType.CALLBACK_SIGNATURE_INVALID, "pawapay:" + LocalDate.now(clock), account.map(ProviderAccountEntity::getId).orElse(null),
                        ExceptionRecorder.Refs.none(), requestId == null ? null : requestId.toString(), null, null,
                        "PawaPay callback refused: " + signature.detail() + " (first of the day; see provider events)");
            } else if (attempt.isEmpty() && refund.isEmpty() && kind != Kind.PAYOUT) {
                exceptions.raise(ExceptionType.CALLBACK_UNKNOWN_TRANSACTION, "pawapay:" + requestId, account.map(ProviderAccountEntity::getId).orElse(null),
                        ExceptionRecorder.Refs.none(), requestId == null ? null : requestId.toString(), null, null,
                        "PawaPay callback for a " + kind + " GU Pay does not know");
            }
        });
        // the check asks PawaPay itself: harmless even if this callback was forged
        UUID jobId = UUID.nameUUIDFromBytes(("callback:" + eventId).getBytes(StandardCharsets.UTF_8));
        attempt.ifPresent(a -> jobs.<PaymentOrchestrator>enqueue(jobId, o -> o.check(a.getId())));
        refund.ifPresent(r -> jobs.<RefundOrchestrator>enqueue(jobId, o -> o.check(r.getId())));
        if (status == SignatureStatus.INVALID || status == SignatureStatus.NOT_SIGNED) {
            log.warn("PawaPay callback {} refused: {}", eventId, signature.detail());
            return ResponseEntity.status(401).build();
        }
        return ResponseEntity.ok().build();
    }

    private static Map<String, String> headers(HttpServletRequest request) {
        Map<String, String> out = new HashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            out.put(name.toLowerCase(Locale.ROOT), String.join(", ", Collections.list(request.getHeaders(name))));
        }
        return out;
    }

    private static UUID uuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
