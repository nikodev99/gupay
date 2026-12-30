package com.globalunderscore.gupay.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Every GU Pay setting ({@code gupay.*}). Secrets come from environment variables or the secret store. */
@ConfigurationProperties(prefix = "gupay")
public record GuPayProperties(
        /* SANDBOX or PRODUCTION: only provider accounts of this environment are used by this deployment. */
        String environment,
        /* Public base URL of the checkout page, e.g. https://pay.globalunderscore.com */
        String publicBaseUrl,
        Checkout checkout,
        Security security,
        Admin admin,
        Webhooks webhooks,
        PawaPay pawapay,
        Simulator simulator,
        Reconciliation reconciliation,
        /* Calling codes by country (ISO alpha-3 → digits) when the provider configuration does not give one. */
        Map<String, String> callingCodes,
        /* Provider credentials by credential_ref (e.g. pawapay-sandbox → API token). Never in the database. */
        Map<String, String> secrets) {

    public record Checkout(Duration defaultTtl, int maxAttempts, Duration notFoundGrace) {
    }

    /**
     * @param hashingKey       HMAC key for API key secrets, checkout tokens, phone search (32+ characters)
     * @param encryptionKeys   key number → base64 of 32 random bytes (AES-256-GCM at rest)
     * @param activeEncryptionKey key number used for new values
     */
    public record Security(String hashingKey, Map<String, String> encryptionKeys, int activeEncryptionKey) {
    }

    /**
     * Admin API = JWT of the GU Admin Console's identity provider.
     *
     * @param issuerUri    OIDC issuer (keys are discovered from it); empty in dev
     * @param audience     expected "aud" value
     * @param rolesClaim   claim holding the roles, dotted path allowed (Keycloak: realm_access.roles)
     * @param rolePrefix   prefix of GU Pay roles in that claim, e.g. "gupay_" for gupay_finance
     * @param mfaClaim     claim proving the authentication methods, usually "amr"
     * @param mfaValues    accepted values proving a second factor
     * @param devJwtSecret dev profile only: HS256 secret for tokens minted by /dev/admin-token
     */
    public record Admin(String issuerUri, String audience, String rolesClaim, String rolePrefix, String mfaClaim,
                        List<String> mfaValues, boolean requireMfa, String devJwtSecret) {
    }

    public record Webhooks(List<String> allowedHostSuffixes, boolean allowInsecureLocalhost, boolean allowPrivateAddresses,
                           Duration connectTimeout, Duration requestTimeout, Duration secretOverlap) {
    }

    /**
     * @param callbackUrl            the exact URL configured in the PawaPay dashboard (used to verify signatures)
     * @param requireSignedCallbacks refuse unsigned callbacks (enable "signed callbacks" in the dashboard)
     */
    public record PawaPay(String sandboxBaseUrl, String productionBaseUrl, String callbackUrl, boolean requireSignedCallbacks,
                          Duration signatureSkew, Duration requestTimeout, Duration configurationTtl) {
    }

    /** Development provider; the server refuses to start with it outside the dev profile. */
    public record Simulator(boolean enabled, Duration completeAfter) {
    }

    /**
     * @param zone                 business day used for daily reconciliation
     * @param stuckAfter           a non-final transaction older than this is reported
     * @param settlementGraceDays  days after the expected settlement date before reporting a missing settlement
     */
    public record Reconciliation(String zone, Duration stuckAfter, int settlementGraceDays) {
    }
}