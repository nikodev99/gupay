package com.globalunderscore.gupay.security;

import com.globalunderscore.gupay.platform.error.ApiException;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Who is calling: an administrator (JWT) or an application (API key). */
public final class Actors {

    private Actors() {
    }

    public static AdminActor admin(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken token)) {
            throw ApiException.unauthorized("An administrator token is required");
        }
        Set<String> roles = token.getAuthorities().stream().map(GrantedAuthority::getAuthority).filter(Objects::nonNull)
                .filter(a -> a.startsWith("ROLE_")).map(a -> a.substring(5)).collect(Collectors.toSet());
        return new AdminActor(token.getToken().getSubject(), token.getName(), roles, request.getRemoteAddr());
    }

    public static ApiClient application() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof ApiClient client)) {
            throw ApiException.unauthorized("An API key is required");
        }
        return client;
    }

    public static void requireScope(ApiClient client, String scope) {
        if (!client.scopes().contains(scope)) {
            throw ApiException.forbidden("insufficient_scope", "This API key does not have the scope " + scope);
        }
    }
}
