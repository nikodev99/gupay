package com.globalunderscore.gupay.config;

import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Refuses to start with a configuration that would be unsafe outside development: simulator on, development JWT
 * secret, insecure webhook targets, missing issuer, unsigned PawaPay callbacks, unknown environment.
 */
@Component
public class StartupGuard implements InitializingBean {

    private final GuPayProperties props;
    private final Environment environment;

    public StartupGuard(GuPayProperties props, Environment environment) {
        this.props = props;
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        if (!List.of("SANDBOX", "PRODUCTION").contains(props.environment())) {
            throw new IllegalStateException("gupay.environment must be SANDBOX or PRODUCTION");
        }
        boolean dev = Arrays.asList(environment.getActiveProfiles()).contains("dev");
        if (dev) {
            return;
        }
        require(!props.simulator().enabled(), "gupay.simulator.enabled is only allowed with the dev profile");
        require(props.admin().devJwtSecret() == null || props.admin().devJwtSecret().isBlank(),
                "gupay.admin.dev-jwt-secret is only allowed with the dev profile");
        require(props.admin().issuerUri() != null && !props.admin().issuerUri().isBlank(),
                "gupay.admin.issuer-uri is required (identity provider of the GU Admin Console)");
        require(props.admin().requireMfa(), "gupay.admin.require-mfa must be true outside dev");
        require(!props.webhooks().allowInsecureLocalhost() && !props.webhooks().allowPrivateAddresses(),
                "insecure webhook targets are only allowed with the dev profile");
        require(props.pawapay().requireSignedCallbacks(), "gupay.pawapay.require-signed-callbacks must be true outside dev");
        require(props.publicBaseUrl() != null && props.publicBaseUrl().startsWith("https://"),
                "gupay.public-base-url must be https");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
