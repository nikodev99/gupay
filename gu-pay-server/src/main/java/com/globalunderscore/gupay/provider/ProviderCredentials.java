package com.globalunderscore.gupay.provider;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.platform.error.ApiException;
import org.springframework.stereotype.Component;

/**
 * API tokens of provider accounts, read from server configuration ({@code gupay.secrets.<credential_ref>}, fed by
 * environment variables or the secret store). Never stored in the database, never returned by any API.
 */
@Component
public class ProviderCredentials {

    private final GuPayProperties props;

    public ProviderCredentials(GuPayProperties props) {
        this.props = props;
    }

    public String token(ProviderAccountEntity account) {
        String secret = props.secrets() == null ? null : props.secrets().get(account.getCredentialRef());
        if (secret == null || secret.isBlank()) {
            throw ApiException.unavailable("provider_not_configured", "The payment provider is not configured");
        }
        return secret;
    }

    public boolean configured(ProviderAccountEntity account) {
        String secret = props.secrets() == null ? null : props.secrets().get(account.getCredentialRef());
        return secret != null && !secret.isBlank();
    }
}
