package com.globalunderscore.gupay.security;

import com.globalunderscore.gupay.platform.crypto.Digests;
import com.globalunderscore.gupay.platform.crypto.KeyedHasher;
import com.globalunderscore.gupay.tenant.ApiCredentialEntity;
import com.globalunderscore.gupay.tenant.ApiCredentialRepository;
import com.globalunderscore.gupay.tenant.TenantEntity;
import com.globalunderscore.gupay.tenant.TenantRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.jspecify.annotations.NonNull;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates applications on /v1/** with "Authorization: Bearer gup_...". Scopes become authorities
 * SCOPE_payments:write... A wrong, revoked or expired key, or a suspended application, gets nothing (401 follows).
 */
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    /** Authentication carrying the {@link ApiClient}. */
    public static final class ApiKeyAuthentication extends AbstractAuthenticationToken {
        private static final long serialVersionUID = 1L;
        private final transient ApiClient client;

        public ApiKeyAuthentication(ApiClient client) {
            super(client.scopes().stream().map(s -> new SimpleGrantedAuthority("SCOPE_" + s)).toList());
            this.client = client;
            setAuthenticated(true);
        }

        @Override
        public Object getCredentials() {
            return "";
        }

        @Override
        public Object getPrincipal() {
            return client;
        }
    }

    private final ApiCredentialRepository credentials;
    private final TenantRepository tenants;
    private final KeyedHasher hasher;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ApiKeyAuthenticationFilter(ApiCredentialRepository credentials, TenantRepository tenants, KeyedHasher hasher,
                                      TransactionTemplate tx, Clock clock) {
        this.credentials = credentials;
        this.tenants = tenants;
        this.hasher = hasher;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            authenticate(header.substring(7).strip()).ifPresent(client ->
                    SecurityContextHolder.getContext().setAuthentication(new ApiKeyAuthentication(client)));
        }
        chain.doFilter(request, response);
    }

    private Optional<ApiClient> authenticate(String key) {
        Optional<ApiKeys.Parsed> parsed = ApiKeys.parse(key);
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        return Optional.ofNullable(tx.execute(status -> {
            ApiCredentialEntity credential = credentials.findByKeyId(parsed.get().keyId()).orElse(null);
            // the hash is computed even for an unknown key id, so timing does not reveal which ids exist
            String presented = hasher.hash("api-key", parsed.get().secret());
            if (credential == null || !Digests.constantTimeEquals(presented, credential.getSecretHash())
                    || !credential.isUsable(now)) {
                return null;
            }
            TenantEntity tenant = tenants.findById(credential.getTenantId()).orElse(null);
            if (tenant == null || !tenant.isActive()) {
                return null;
            }
            if (credential.touch(now)) {
                credentials.save(credential);
            }
            return new ApiClient(tenant.getId(), tenant.getCode(), credential.getId(), credential.scopeSet());
        }));
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/v1/") || path.startsWith("/v1/webhooks/");
    }
}
