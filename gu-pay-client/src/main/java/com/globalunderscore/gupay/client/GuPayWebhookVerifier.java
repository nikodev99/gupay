package com.globalunderscore.gupay.client;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Verifies a GU Pay webhook before anything is done with it.
 *
 * <pre>
 * GU-Pay-Event-Id:  &lt;uuid&gt;
 * GU-Pay-Signature: t=&lt;unix seconds&gt;,v1=&lt;hex&gt;[,v1=&lt;hex&gt;]
 * v1 = hex(HMAC-SHA256(secret, t + "." + eventId + "." + raw body))
 * </pre>
 * Give the <b>raw</b> body bytes (not re-serialised JSON) and every secret currently valid (the current one, plus the
 * previous one during a rotation). Then still check that the payment reference, amount and currency match your own
 * invoice, and process the event idempotently (same event id or same payment id = already done).
 */
public final class GuPayWebhookVerifier {

    public static final String HEADER_SIGNATURE = "GU-Pay-Signature";
    public static final String HEADER_EVENT_ID = "GU-Pay-Event-Id";

    /** Result of a successful verification. */
    public record Verified(String eventId, Instant signedAt) {
    }

    private final List<byte[]> secrets;
    private final Duration tolerance;
    private final Clock clock;

    public GuPayWebhookVerifier(List<String> secrets) {
        this(secrets, Duration.ofMinutes(5), Clock.systemUTC());
    }

    public GuPayWebhookVerifier(List<String> secrets, Duration tolerance, Clock clock) {
        if (secrets == null || secrets.isEmpty()) {
            throw new IllegalArgumentException("at least one webhook secret is required");
        }
        this.secrets = secrets.stream().map(s -> s.getBytes(StandardCharsets.UTF_8)).toList();
        this.tolerance = tolerance;
        this.clock = clock;
    }

    /**
     * @throws GuPayWebhookException when the event must be rejected (answer 400 or 401, do not process)
     */
    public Verified verify(String signatureHeader, String eventIdHeader, byte[] rawBody) {
        if (signatureHeader == null || eventIdHeader == null || rawBody == null) {
            throw new GuPayWebhookException("missing signature headers or body");
        }
        if (!eventIdHeader.matches("[0-9a-fA-F-]{36}")) {
            throw new GuPayWebhookException("invalid event id");
        }
        Long timestamp = null;
        List<String> signatures = new ArrayList<>();
        for (String part : signatureHeader.split(",")) {
            String p = part.strip();
            if (p.startsWith("t=")) {
                try {
                    timestamp = Long.parseLong(p.substring(2));
                } catch (NumberFormatException e) {
                    throw new GuPayWebhookException("invalid timestamp");
                }
            } else if (p.startsWith("v1=")) {
                signatures.add(p.substring(3));
            }
        }
        if (timestamp == null || signatures.isEmpty()) {
            throw new GuPayWebhookException("malformed signature header");
        }
        Instant signedAt = Instant.ofEpochSecond(timestamp);
        Instant now = clock.instant();
        if (signedAt.isBefore(now.minus(tolerance)) || signedAt.isAfter(now.plus(tolerance))) {
            throw new GuPayWebhookException("signature timestamp outside the allowed window");
        }
        byte[] prefix = (timestamp + "." + eventIdHeader + ".").getBytes(StandardCharsets.UTF_8);
        byte[] signed = new byte[prefix.length + rawBody.length];
        System.arraycopy(prefix, 0, signed, 0, prefix.length);
        System.arraycopy(rawBody, 0, signed, prefix.length, rawBody.length);
        for (byte[] secret : secrets) {
            byte[] expected = HexFormat.of().formatHex(hmac(secret, signed)).getBytes(StandardCharsets.US_ASCII);
            for (String candidate : signatures) {
                if (MessageDigest.isEqual(expected, candidate.getBytes(StandardCharsets.US_ASCII))) {
                    return new Verified(eventIdHeader, signedAt);
                }
            }
        }
        throw new GuPayWebhookException("signature mismatch");
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
