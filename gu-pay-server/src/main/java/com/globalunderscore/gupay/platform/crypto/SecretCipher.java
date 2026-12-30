package com.globalunderscore.gupay.platform.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM encryption of data at rest (phone numbers, webhook secrets, raw provider callbacks).
 * Format: {@code k<keyNo>:<base64(iv | ciphertext+tag)>}. Several keys can be loaded so the active key can be rotated
 * while older values stay readable.
 */
public final class SecretCipher {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final Map<Integer, SecretKeySpec> keys = new HashMap<>();
    private final int activeKeyNo;
    private final SecureRandom random = new SecureRandom();

    /**
     * @param base64Keys key number → base64 of 32 random bytes
     * @param activeKeyNo key used to encrypt new values
     */
    public SecretCipher(Map<Integer, String> base64Keys, int activeKeyNo) {
        base64Keys.forEach((no, b64) -> {
            byte[] raw = Base64.getDecoder().decode(b64.trim());
            if (raw.length != 32) {
                throw new IllegalArgumentException("encryption key " + no + " must be 32 bytes (base64 of 32 random bytes)");
            }
            keys.put(no, new SecretKeySpec(raw, "AES"));
        });
        if (!keys.containsKey(activeKeyNo)) {
            throw new IllegalArgumentException("active encryption key " + activeKeyNo + " is not configured");
        }
        this.activeKeyNo = activeKeyNo;
    }

    public String encrypt(String plain) {
        if (plain == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keys.get(activeKeyNo), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(("k" + activeKeyNo).getBytes(StandardCharsets.US_ASCII));
            byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[IV_BYTES + sealed.length];
            System.arraycopy(iv, 0, out, 0, IV_BYTES);
            System.arraycopy(sealed, 0, out, IV_BYTES, sealed.length);
            return "k" + activeKeyNo + ":" + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("encryption failed", e);
        }
    }

    public String decrypt(String stored) {
        if (stored == null) {
            return null;
        }
        int colon = stored.indexOf(':');
        if (!stored.startsWith("k") || colon < 2) {
            throw new IllegalArgumentException("not an encrypted value");
        }
        int keyNo = Integer.parseInt(stored.substring(1, colon));
        SecretKeySpec key = keys.get(keyNo);
        if (key == null) {
            throw new IllegalStateException("encryption key " + keyNo + " is not loaded");
        }
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(colon + 1));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV_BYTES));
            cipher.updateAAD(("k" + keyNo).getBytes(StandardCharsets.US_ASCII));
            return new String(cipher.doFinal(all, IV_BYTES, all.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("decryption failed (wrong key or altered value)", e);
        }
    }
}
