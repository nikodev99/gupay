package com.globalunderscore.gupay.security;

import java.util.Set;
import java.util.UUID;

/** The application authenticated by an API key. */
public record ApiClient(UUID tenantId, String tenantCode, UUID credentialId, Set<String> scopes) {

    public ApiClient {
        scopes = Set.copyOf(scopes);
    }

    public String ref() {
        return "api:" + tenantCode;
    }
}
