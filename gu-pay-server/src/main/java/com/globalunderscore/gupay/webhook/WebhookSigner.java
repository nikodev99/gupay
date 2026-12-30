package com.globalunderscore.gupay.webhook;

import com.globalunderscore.gupay.platform.crypto.Digests;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Signature of application webhooks (GU Pay → FMS, EduSysPro, GU website).
 *
 * <pre>
 * GU-Pay-Event-Id:  6f0c…            (also in the body)
 * GU-Pay-Signature: t=1766487600,v1=&lt;hex&gt;[,v1=&lt;hex&gt;]
 * v1 = hex(HMAC-SHA256(secret, t + "." + eventId + "." + exact body bytes))
 * </pre>
 * During a secret rotation the body is signed with every secret still valid, so the application accepts it with
 * either the old or the new secret. The same algorithm is in {@code gu-pay-client} (GuPayWebhookVerifier).
 */
public final class WebhookSigner {

    public static final String HEADER_SIGNATURE = "GU-Pay-Signature";
    public static final String HEADER_EVENT_ID = "GU-Pay-Event-Id";
    public static final String HEADER_DELIVERY_ID = "GU-Pay-Delivery-Id";

    private WebhookSigner() {
    }

    public static String signatureHeader(List<String> secrets, long timestampSeconds, String eventId, String body) {
        if (secrets.isEmpty()) {
            throw new IllegalStateException("no signing secret");
        }
        String signed = timestampSeconds + "." + eventId + "." + body;
        return "t=" + timestampSeconds + "," + secrets.stream()
                .map(s -> "v1=" + Digests.hmacSha256Hex(s.getBytes(StandardCharsets.UTF_8), signed))
                .collect(Collectors.joining(","));
    }

    /** New secret given once to the application: "gpwhsec_" + 32 random bytes, base64url. */
    public static String newSecret() {
        return "gpwhsec_" + Digests.randomToken(32);
    }
}
