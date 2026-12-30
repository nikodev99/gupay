package com.globalunderscore.gupay.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.platform.crypto.Digests;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/**
 * Development only: mints HS256 admin tokens so the admin API can be tried without the identity provider.
 * {@code curl -X POST localhost:8090/dev/admin-token -H 'Content-Type: application/json'
 *  -d '{"subject":"alice","name":"Alice","roles":["FINANCE"]}'}
 */
@RestController
@Profile("dev")
public class DevAdminTokenController {

    public record TokenRequest(String subject, String name, List<String> roles) {
    }

    public record TokenResponse(String accessToken, long expiresInSeconds) {
    }

    private final GuPayProperties props;
    private final JsonMapper json;
    private final Clock clock;

    public DevAdminTokenController(GuPayProperties props, JsonMapper json, Clock clock) {
        this.props = props;
        this.json = json;
        this.clock = clock;
    }

    @PostMapping("/dev/admin-token")
    public TokenResponse mint(@RequestBody TokenRequest request) {
        long now = clock.instant().getEpochSecond();
        long ttl = Duration.ofHours(8).toSeconds();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", request.subject());
        claims.put("name", request.name());
        claims.put("aud", List.of(props.admin().audience()));
        claims.put("iat", now);
        claims.put("exp", now + ttl);
        claims.put("amr", List.of("pwd", "otp"));
        String prefix = props.admin().rolePrefix() == null ? "" : props.admin().rolePrefix();
        Map<String, Object> node = claims;
        String[] path = props.admin().rolesClaim().split("\\.");
        for (int i = 0; i < path.length - 1; i++) {
            Map<String, Object> child = new LinkedHashMap<>();
            node.put(path[i], child);
            node = child;
        }
        node.put(path[path.length - 1], request.roles().stream().map(r -> prefix + r.toLowerCase(java.util.Locale.ROOT)).toList());
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        String header = b64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = b64.encodeToString(json.writeValueAsString(claims).getBytes(StandardCharsets.UTF_8));
        byte[] signature = Digests.hmacSha256(props.admin().devJwtSecret().getBytes(StandardCharsets.UTF_8),
                (header + "." + payload).getBytes(StandardCharsets.UTF_8));
        return new TokenResponse(header + "." + payload + "." + b64.encodeToString(signature), ttl);
    }
}
