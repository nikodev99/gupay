package com.globalunderscore.gupay.provider.pawapay;

import com.globalunderscore.gupay.platform.crypto.Digests;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Verifies PawaPay signed callbacks (RFC 9421, label {@code sig-pp}, ECDSA P-256 / SHA-256, DER signature,
 * Content-Digest SHA-512 of the raw body). @authority, @path and @query come from the callback URL configured in the
 * PawaPay dashboard, not from the Host header (a proxy may change it) — as PawaPay's signature guide requires.
 * A valid signature proves PawaPay sent the message; GU Pay still confirms the status with the API before acting.
 */
public final class PawaPaySignatureVerifier {

    public enum Outcome { VALID, INVALID, NOT_SIGNED, UNKNOWN_KEY }

    public record Result(Outcome outcome, String keyId, String detail) {
    }

    private static final String LABEL = "sig-pp";
    private static final String ALG = "ecdsa-p256-sha256";

    private final URI callbackUrl;
    private final Duration allowedSkew;

    public PawaPaySignatureVerifier(URI callbackUrl, Duration allowedSkew) {
        this.callbackUrl = callbackUrl;
        this.allowedSkew = allowedSkew;
    }

    /**
     * @param headers lower-case header name → value
     * @param keys    key id → public key, null when unknown
     */
    public Result verify(String method, Map<String, String> headers, byte[] body, Function<String, PublicKey> keys, Instant now) {
        String signatureInput = headers.get("signature-input");
        String signature = headers.get("signature");
        if (signatureInput == null || signature == null) {
            return new Result(Outcome.NOT_SIGNED, null, "no signature headers");
        }
        try {
            String digestProblem = checkDigest(headers.get("content-digest"), body);
            if (digestProblem != null) {
                return new Result(Outcome.INVALID, null, digestProblem);
            }
            StructuredFields.Member input = StructuredFields.parseDictionary(signatureInput).get(LABEL);
            StructuredFields.Member sig = StructuredFields.parseDictionary(signature).get(LABEL);
            if (input == null || sig == null || input.innerList() == null || sig.bytes() == null) {
                return new Result(Outcome.INVALID, null, "no " + LABEL + " signature");
            }
            Map<String, String> params = input.params();
            String keyId = params.get("keyid");
            if (!ALG.equals(params.get("alg"))) {
                return new Result(Outcome.INVALID, keyId, "unexpected algorithm " + params.get("alg"));
            }
            List<String> components = input.innerList();
            String query = callbackUrl.getRawQuery();
            for (String required : query == null ? List.of("@method", "@authority", "@path", "content-digest")
                    : List.of("@method", "@authority", "@path", "@query", "content-digest")) {
                if (!components.contains(required)) {
                    return new Result(Outcome.INVALID, keyId, "signature does not cover " + required);
                }
            }
            String timeProblem = checkTimes(params, now);
            if (timeProblem != null) {
                return new Result(Outcome.INVALID, keyId, timeProblem);
            }
            PublicKey key = keyId == null ? null : keys.apply(keyId);
            if (key == null) {
                return new Result(Outcome.UNKNOWN_KEY, keyId, "unknown key id");
            }
            String base = signatureBase(method, headers, components, input.rawValue());
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(key);
            verifier.update(base.getBytes(StandardCharsets.UTF_8));
            boolean ok = verifier.verify(Base64.getDecoder().decode(sig.bytes()));
            return ok ? new Result(Outcome.VALID, keyId, "ok") : new Result(Outcome.INVALID, keyId, "signature mismatch");
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            return new Result(Outcome.INVALID, null, "malformed signature: " + e.getClass().getSimpleName());
        }
    }

    /** RFC 9421 §2.5 signature base. */
    String signatureBase(String method, Map<String, String> headers, List<String> components, String signatureParams) {
        StringBuilder base = new StringBuilder();
        for (String component : components) {
            base.append('"').append(component).append("\": ").append(componentValue(component, method, headers)).append('\n');
        }
        base.append("\"@signature-params\": ").append(signatureParams);
        return base.toString();
    }

    private String componentValue(String component, String method, Map<String, String> headers) {
        return switch (component) {
            case "@method" -> method.toUpperCase(Locale.ROOT);
            case "@authority" -> authority(callbackUrl);
            case "@path" -> callbackUrl.getRawPath() == null || callbackUrl.getRawPath().isEmpty() ? "/" : callbackUrl.getRawPath();
            case "@query" -> "?" + (callbackUrl.getRawQuery() == null ? "" : callbackUrl.getRawQuery());
            case "@target-uri" -> callbackUrl.toString();
            case "@scheme" -> callbackUrl.getScheme().toLowerCase(Locale.ROOT);
            default -> {
                if (component.startsWith("@")) {
                    throw new IllegalArgumentException("unsupported derived component " + component);
                }
                String value = headers.get(component.toLowerCase(Locale.ROOT));
                if (value == null) {
                    throw new IllegalArgumentException("covered header missing: " + component);
                }
                yield value.strip();
            }
        };
    }

    static String authority(URI uri) {
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        boolean defaultPort = port == -1 || ("https".equalsIgnoreCase(uri.getScheme()) && port == 443)
                || ("http".equalsIgnoreCase(uri.getScheme()) && port == 80);
        return defaultPort ? host : host + ":" + port;
    }

    private String checkTimes(Map<String, String> params, Instant now) {
        try {
            if (params.containsKey("created")) {
                Instant created = Instant.ofEpochSecond(Long.parseLong(params.get("created")));
                if (created.isAfter(now.plus(allowedSkew))) {
                    return "signature created in the future";
                }
            }
            if (params.containsKey("expires")) {
                Instant expires = Instant.ofEpochSecond(Long.parseLong(params.get("expires")));
                if (expires.plus(allowedSkew).isBefore(now)) {
                    return "signature expired";
                }
            }
            return null;
        } catch (NumberFormatException e) {
            return "invalid signature timestamps";
        }
    }

    private static String checkDigest(String header, byte[] body) {
        if (header == null) {
            return "no Content-Digest";
        }
        Map<String, StructuredFields.Member> digests = StructuredFields.parseDictionary(header);
        StructuredFields.Member sha512 = digests.get("sha-512");
        StructuredFields.Member sha256 = digests.get("sha-256");
        if (sha512 == null && sha256 == null) {
            return "Content-Digest without sha-512 or sha-256";
        }
        boolean ok = true;
        if (sha512 != null) {
            ok &= MessageDigest.isEqual(Digests.digest("SHA-512", body), Base64.getDecoder().decode(sha512.bytes()));
        }
        if (sha256 != null) {
            ok &= MessageDigest.isEqual(Digests.digest("SHA-256", body), Base64.getDecoder().decode(sha256.bytes()));
        }
        return ok ? null : "Content-Digest does not match the body";
    }
}
