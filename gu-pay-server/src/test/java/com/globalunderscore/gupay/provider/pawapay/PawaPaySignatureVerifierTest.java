package com.globalunderscore.gupay.provider.pawapay;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.globalunderscore.gupay.platform.crypto.Digests;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Builds callbacks the way PawaPay's signature guide describes (label sig-pp, ECDSA P-256 SHA-256, DER signature,
 * Content-Digest sha-512, components @method @authority @path signature-date content-digest content-type) and checks
 * the verifier. Interoperability with PawaPay's real keys must still be confirmed in the sandbox.
 */
class PawaPaySignatureVerifierTest {

    private static final URI CALLBACK = URI.create("https://pay.globalunderscore.com/v1/webhooks/providers/pawapay");
    private static final String BODY = "{\"depositId\":\"8917c345-4791-4285-a416-62f24b6982db\",\"status\":\"COMPLETED\","
            + "\"amount\":\"15000\",\"currency\":\"XAF\",\"country\":\"COG\"}";
    private final Instant now = Instant.ofEpochSecond(1_766_487_600L);
    private final PawaPaySignatureVerifier verifier = new PawaPaySignatureVerifier(CALLBACK, Duration.ofSeconds(30));

    private record Signed(Map<String, String> headers, KeyPair keys) {
    }

    private Signed sign(String body, long created, String alg, List<String> components) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair keys = gen.generateKeyPair();
        Map<String, String> headers = new HashMap<>();
        headers.put("content-type", "application/json");
        headers.put("signature-date", "2026-12-23T10:00:00Z");
        headers.put("content-digest", "sha-512=:" + Base64.getEncoder().encodeToString(
                Digests.digest("SHA-512", body.getBytes(StandardCharsets.UTF_8))) + ":");
        StringBuilder list = new StringBuilder("(");
        for (int i = 0; i < components.size(); i++) {
            list.append(i == 0 ? "" : " ").append('"').append(components.get(i)).append('"');
        }
        String params = list + ");alg=\"" + alg + "\";keyid=\"HTTP_EC_P256_KEY:1\";created=" + created + ";expires=" + (created + 60);
        headers.put("signature-input", "sig-pp=" + params);
        String base = verifier.signatureBase("POST", headers, components, params);
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(keys.getPrivate());
        s.update(base.getBytes(StandardCharsets.UTF_8));
        headers.put("signature", "sig-pp=:" + Base64.getEncoder().encodeToString(s.sign()) + ":");
        return new Signed(headers, keys);
    }

    private static final List<String> COMPONENTS = List.of("@method", "@authority", "@path", "signature-date", "content-digest",
            "content-type");

    @Test
    void acceptsAPawaPayStyleSignedCallback() throws Exception {
        Signed s = sign(BODY, now.getEpochSecond(), "ecdsa-p256-sha256", COMPONENTS);
        var r = verifier.verify("POST", s.headers(), BODY.getBytes(StandardCharsets.UTF_8),
                id -> id.equals("HTTP_EC_P256_KEY:1") ? s.keys().getPublic() : null, now);
        assertEquals(PawaPaySignatureVerifier.Outcome.VALID, r.outcome(), r.detail());
    }

    @Test
    void rejectsAnAlteredBody() throws Exception {
        Signed s = sign(BODY, now.getEpochSecond(), "ecdsa-p256-sha256", COMPONENTS);
        byte[] altered = BODY.replace("15000", "150000").getBytes(StandardCharsets.UTF_8);
        var r = verifier.verify("POST", s.headers(), altered, id -> s.keys().getPublic(), now);
        assertEquals(PawaPaySignatureVerifier.Outcome.INVALID, r.outcome());
    }

    @Test
    void rejectsAnotherKeyAnExpiredSignatureAndMissingComponents() throws Exception {
        Signed s = sign(BODY, now.getEpochSecond(), "ecdsa-p256-sha256", COMPONENTS);
        Signed other = sign(BODY, now.getEpochSecond(), "ecdsa-p256-sha256", COMPONENTS);
        assertEquals(PawaPaySignatureVerifier.Outcome.INVALID, verifier.verify("POST", s.headers(),
                BODY.getBytes(StandardCharsets.UTF_8), id -> other.keys().getPublic(), now).outcome());
        Signed old = sign(BODY, now.getEpochSecond() - 600, "ecdsa-p256-sha256", COMPONENTS);
        assertEquals(PawaPaySignatureVerifier.Outcome.INVALID, verifier.verify("POST", old.headers(),
                BODY.getBytes(StandardCharsets.UTF_8), id -> old.keys().getPublic(), now).outcome());
        Signed partial = sign(BODY, now.getEpochSecond(), "ecdsa-p256-sha256", List.of("@method", "content-digest"));
        assertEquals(PawaPaySignatureVerifier.Outcome.INVALID, verifier.verify("POST", partial.headers(),
                BODY.getBytes(StandardCharsets.UTF_8), id -> partial.keys().getPublic(), now).outcome());
        Signed rsa = sign(BODY, now.getEpochSecond(), "rsa-v1_5-sha256", COMPONENTS);
        assertEquals(PawaPaySignatureVerifier.Outcome.INVALID, verifier.verify("POST", rsa.headers(),
                BODY.getBytes(StandardCharsets.UTF_8), id -> rsa.keys().getPublic(), now).outcome());
    }

    @Test
    void reportsUnsignedAndUnknownKey() throws Exception {
        assertEquals(PawaPaySignatureVerifier.Outcome.NOT_SIGNED, verifier.verify("POST", Map.of(),
                BODY.getBytes(StandardCharsets.UTF_8), id -> null, now).outcome());
        Signed s = sign(BODY, now.getEpochSecond(), "ecdsa-p256-sha256", COMPONENTS);
        assertEquals(PawaPaySignatureVerifier.Outcome.UNKNOWN_KEY, verifier.verify("POST", s.headers(),
                BODY.getBytes(StandardCharsets.UTF_8), id -> null, now).outcome());
    }

    @Test
    void parsesSeveralSignaturesAndQuotedCommas() {
        var dict = StructuredFields.parseDictionary(
                "other=(\"@path\");keyid=\"a,b\";created=1, sig-pp=(\"@method\" \"@path\");alg=\"ecdsa-p256-sha256\";keyid=\"K:1\"");
        assertEquals(List.of("@method", "@path"), dict.get("sig-pp").innerList());
        assertEquals("K:1", dict.get("sig-pp").params().get("keyid"));
        assertEquals("a,b", dict.get("other").params().get("keyid"));
        assertEquals("(\"@method\" \"@path\");alg=\"ecdsa-p256-sha256\";keyid=\"K:1\"", dict.get("sig-pp").rawValue());
        assertEquals("pay.example.com:8443", PawaPaySignatureVerifier.authority(URI.create("https://Pay.example.com:8443/x")));
    }
}
