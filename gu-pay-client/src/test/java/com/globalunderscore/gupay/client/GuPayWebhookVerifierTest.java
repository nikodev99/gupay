package com.globalunderscore.gupay.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class GuPayWebhookVerifierTest {

    private static final String EVENT = "0194f0c2-7b3a-7c11-9a2e-3f1d2c4b5a69";
    private static final String BODY = "{\"id\":\"" + EVENT + "\",\"type\":\"payment.succeeded\",\"data\":{\"amountMinor\":15000}}";
    private static final String CURRENT = "gpwhsec_current_secret_value_for_tests_0001";
    private static final String PREVIOUS = "gpwhsec_previous_secret_value_for_tests_002";
    private final Instant now = Instant.parse("2026-12-23T12:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);

    private static String sign(String secret, long t, String eventId, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal((t + "." + eventId + "." + body).getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void acceptsAValidSignatureAndEitherSecretDuringRotation() throws Exception {
        long t = now.getEpochSecond();
        String header = "t=" + t + ",v1=" + sign(PREVIOUS, t, EVENT, BODY);
        var onlyNew = new GuPayWebhookVerifier(List.of(CURRENT, PREVIOUS), Duration.ofMinutes(5), clock);
        assertEquals(EVENT, onlyNew.verify(header, EVENT, BODY.getBytes(StandardCharsets.UTF_8)).eventId());
        String both = "t=" + t + ",v1=" + sign(CURRENT, t, EVENT, BODY) + ",v1=" + sign(PREVIOUS, t, EVENT, BODY);
        var current = new GuPayWebhookVerifier(List.of(CURRENT), Duration.ofMinutes(5), clock);
        assertEquals(EVENT, current.verify(both, EVENT, BODY.getBytes(StandardCharsets.UTF_8)).eventId());
    }

    @Test
    void rejectsAlteredBodiesOtherEventsOldSignaturesAndWrongSecrets() throws Exception {
        long t = now.getEpochSecond();
        var v = new GuPayWebhookVerifier(List.of(CURRENT), Duration.ofMinutes(5), clock);
        String header = "t=" + t + ",v1=" + sign(CURRENT, t, EVENT, BODY);
        assertThrows(GuPayWebhookException.class, () -> v.verify(header, EVENT, BODY.replace("15000", "1").getBytes(StandardCharsets.UTF_8)));
        assertThrows(GuPayWebhookException.class, () -> v.verify(header, "0194f0c2-7b3a-7c11-9a2e-000000000000",
                BODY.getBytes(StandardCharsets.UTF_8)));
        long old = t - 600;
        String stale = "t=" + old + ",v1=" + sign(CURRENT, old, EVENT, BODY);
        assertThrows(GuPayWebhookException.class, () -> v.verify(stale, EVENT, BODY.getBytes(StandardCharsets.UTF_8)));
        String other = "t=" + t + ",v1=" + sign(PREVIOUS, t, EVENT, BODY);
        assertThrows(GuPayWebhookException.class, () -> v.verify(other, EVENT, BODY.getBytes(StandardCharsets.UTF_8)));
        assertThrows(GuPayWebhookException.class, () -> v.verify("v1=abc", EVENT, BODY.getBytes(StandardCharsets.UTF_8)));
        assertThrows(GuPayWebhookException.class, () -> v.verify(null, EVENT, BODY.getBytes(StandardCharsets.UTF_8)));
    }
}
