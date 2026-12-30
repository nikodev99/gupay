package com.globalunderscore.gupay.provider.pawapay;

import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import static com.globalunderscore.gupay.provider.pawapay.PawaPayClient.text;

/**
 * PawaPay callback-signing public keys ({@code GET /v2/public-key/http}), cached per environment as PawaPay asks:
 * re-fetched when a callback names an unknown key id (at most every 5 minutes) and at least daily. Never hard-coded.
 */
@Component
public class PawaPayKeys {

    private static final Logger log = LoggerFactory.getLogger(PawaPayKeys.class);
    private static final Duration MIN_REFETCH = Duration.ofMinutes(5);
    private static final Duration MAX_AGE = Duration.ofHours(24);

    private record Keys(Map<String, PublicKey> byId, Instant fetchedAt) {
    }

    private final PawaPayClient client;
    private final Clock clock;
    private final Map<ProviderAccountEntity.Environment, Keys> cache = new ConcurrentHashMap<>();

    public PawaPayKeys(PawaPayClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    /** Key for an id; fetches the list again if the id is unknown and the last fetch is old enough. */
    public PublicKey key(ProviderAccountEntity account, String keyId) {
        Keys keys = cache.get(account.getEnvironment());
        Instant now = clock.instant();
        boolean stale = keys == null || keys.fetchedAt().plus(MAX_AGE).isBefore(now);
        boolean unknown = keys != null && !keys.byId().containsKey(keyId) && keys.fetchedAt().plus(MIN_REFETCH).isBefore(now);
        if (stale || unknown) {
            keys = fetch(account, now);
        }
        return keys == null ? null : keys.byId().get(keyId);
    }

    public void refresh(ProviderAccountEntity account) {
        fetch(account, clock.instant());
    }

    private Keys fetch(ProviderAccountEntity account, Instant now) {
        PawaPayClient.Response response = client.get(account, "/v2/public-key/http");
        if (!response.ok() || !response.body().isArray()) {
            log.warn("PawaPay public keys unavailable (HTTP {})", response.status());
            return cache.get(account.getEnvironment());
        }
        Map<String, PublicKey> byId = new ConcurrentHashMap<>();
        for (JsonNode entry : response.body()) {
            String id = text(entry.path("id"));
            String pem = text(entry.path("key"));
            if (id != null && pem != null) {
                try {
                    byId.put(id, parsePem(pem));
                } catch (Exception e) {
                    log.warn("PawaPay public key {} could not be read", id);
                }
            }
        }
        Keys keys = new Keys(byId, now);
        cache.put(account.getEnvironment(), keys);
        return keys;
    }

    static PublicKey parsePem(String pem) throws java.security.GeneralSecurityException {
        String base64 = pem.replace("-----BEGIN PUBLIC KEY-----", "").replace("-----END PUBLIC KEY-----", "").replaceAll("\\s", "");
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
    }
}
