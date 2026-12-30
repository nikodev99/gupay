package com.globalunderscore.gupay.security;

import com.globalunderscore.gupay.platform.crypto.Digests;
import java.util.Optional;

/** API key format: {@code gup_<keyId>_<secret>} — keyId 16 characters [a-z2-9], secret 43 characters base64url. */
public final class ApiKeys {

    public record Parsed(String keyId, String secret) {
    }

    public record Generated(String keyId, String secret, String fullKey) {
    }

    private ApiKeys() {
    }

    public static Generated generate() {
        String keyId = Digests.randomAlphanumeric(16);
        String secret = Digests.randomToken(32);
        return new Generated(keyId, secret, "gup_" + keyId + "_" + secret);
    }

    public static Optional<Parsed> parse(String value) {
        if (value == null || !value.startsWith("gup_") || value.length() > 120) {
            return Optional.empty();
        }
        String rest = value.substring(4);
        int sep = rest.indexOf('_');
        if (sep < 12 || sep > 24) {
            return Optional.empty();
        }
        String keyId = rest.substring(0, sep);
        String secret = rest.substring(sep + 1);
        if (!keyId.matches("[a-z0-9]+") || !secret.matches("[A-Za-z0-9_-]{20,}")) {
            return Optional.empty();
        }
        return Optional.of(new Parsed(keyId, secret));
    }
}
