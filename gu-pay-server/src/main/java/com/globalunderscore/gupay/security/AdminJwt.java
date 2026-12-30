package com.globalunderscore.gupay.security;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.crypto.spec.SecretKeySpec;

import com.globalunderscore.gupay.config.GuPayProperties;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Admin tokens: JWTs of the GU Admin Console's identity provider (keys discovered from the issuer). Checked: issuer,
 * expiry, audience, and a second factor in "amr". Roles come from a configurable claim ("roles", or
 * "realm_access.roles" for Keycloak) with a prefix ("gupay_finance" → FINANCE). In dev, tokens are HS256 with a local
 * secret (see DevAdminTokenController); the server refuses that secret outside the dev profile.
 */
public final class AdminJwt {

    private AdminJwt() {
    }

    public static JwtDecoder decoder(GuPayProperties.Admin admin) {
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        NimbusJwtDecoder decoder;
        if (admin.issuerUri() != null && !admin.issuerUri().isBlank()) {
            decoder = NimbusJwtDecoder.withIssuerLocation(admin.issuerUri()).build();
            validators.add(JwtValidators.createDefaultWithIssuer(admin.issuerUri()));
        } else {
            byte[] secret = admin.devJwtSecret().getBytes(StandardCharsets.UTF_8);
            decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(secret, "HmacSHA256")).build();
            validators.add(JwtValidators.createDefault());
        }
        validators.add(audience(admin.audience()));
        if (admin.requireMfa()) {
            validators.add(mfa(admin.mfaClaim(), admin.mfaValues()));
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        return decoder;
    }

    public static Converter<Jwt, AbstractAuthenticationToken> converter(GuPayProperties.Admin admin) {
        return jwt -> {
            Set<String> roles = roles(jwt.getClaims(), admin.rolesClaim(), admin.rolePrefix());
            Collection<GrantedAuthority> authorities = roles.stream()
                    .map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList();
            return new JwtAuthenticationToken(jwt, authorities, displayName(jwt));
        };
    }

    static OAuth2TokenValidator<Jwt> audience(String audience) {
        return jwt -> jwt.getAudience() != null && jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Wrong audience", null));
    }

    static OAuth2TokenValidator<Jwt> mfa(String claim, List<String> accepted) {
        return jwt -> {
            Object value = jwt.getClaims().get(claim);
            boolean ok = value instanceof Collection<?> methods && methods.stream().anyMatch(m -> accepted.contains(String.valueOf(m)));
            return ok ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "A second authentication factor is required", null));
        };
    }

    /** Roles found at a dotted claim path, keeping only GU Pay roles. */
    public static Set<String> roles(Map<String, Object> claims, String path, String prefix) {
        Object node = claims;
        for (String part : path.split("\\.")) {
            node = node instanceof Map<?, ?> map ? map.get(part) : null;
        }
        if (!(node instanceof Collection<?> values)) {
            return Set.of();
        }
        String p = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        return values.stream().map(v -> String.valueOf(v).toLowerCase(Locale.ROOT))
                .filter(v -> v.startsWith(p))
                .map(v -> v.substring(p.length()).toUpperCase(Locale.ROOT))
                .filter(Roles.ALL::contains)
                .collect(Collectors.toUnmodifiableSet());
    }

    static String displayName(Jwt jwt) {
        for (String claim : List.of("name", "preferred_username", "email")) {
            Object v = jwt.getClaims().get(claim);
            if (v != null) {
                return String.valueOf(v);
            }
        }
        return jwt.getSubject();
    }
}
