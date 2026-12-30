package com.globalunderscore.gupay.platform.crypto;

import java.nio.charset.StandardCharsets;

/**
 * HMAC-SHA256 with a server key ("pepper") for values that are looked up but must not be readable or guessable from
 * a database copy: API key secrets, checkout tokens, phone numbers used for search.
 */
public final class KeyedHasher {

    private final byte[] key;

    public KeyedHasher(String secret) {
        if (secret == null || secret.length() < 32) {
            throw new IllegalArgumentException("the hashing key must be at least 32 characters");
        }
        this.key = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String hash(String purpose, String value) {
        return Digests.hmacSha256Hex(key, purpose + ":" + value);
    }
}
