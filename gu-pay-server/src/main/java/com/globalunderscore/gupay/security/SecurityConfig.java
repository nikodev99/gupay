package com.globalunderscore.gupay.security;

import java.time.Clock;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.platform.crypto.KeyedHasher;
import com.globalunderscore.gupay.tenant.ApiCredentialRepository;
import com.globalunderscore.gupay.tenant.TenantRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Four filter chains:
 * <ol>
 *   <li>/admin/** — JWT of the admin identity provider, roles checked per endpoint with @PreAuthorize;</li>
 *   <li>/v1/** — application API keys; /v1/webhooks/providers/** is public (signature + status check);</li>
 *   <li>/checkout-api/**, /actuator/health, /dev/** — public (checkout token, rate limits; /dev only exists in dev);</li>
 *   <li>everything else — denied.</li>
 * </ol>
 * Stateless, no session, no CSRF token (no cookie authentication anywhere).
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    JwtDecoder adminJwtDecoder(GuPayProperties props) {
        return AdminJwt.decoder(props.admin());
    }

    @Bean
    @Order(1)
    SecurityFilterChain adminChain(HttpSecurity http, JwtDecoder adminJwtDecoder, GuPayProperties props) throws Exception {
        http.securityMatcher("/admin/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> j.decoder(adminJwtDecoder)
                        .jwtAuthenticationConverter(AdminJwt.converter(props.admin()))));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain applicationChain(HttpSecurity http, ApiCredentialRepository credentials, TenantRepository tenants,
                                         KeyedHasher hasher, TransactionTemplate tx, Clock clock) throws Exception {
        // not a @Bean: a Filter bean would also be registered by Spring Boot outside the security chain
        ApiKeyAuthenticationFilter apiKeys = new ApiKeyAuthenticationFilter(credentials, tenants, hasher, tx, clock);
        http.securityMatcher("/v1/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(apiKeys, AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/v1/webhooks/providers/**").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
        return http.build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain publicChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/checkout-api/**", "/actuator/health", "/dev/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @Order(4)
    SecurityFilterChain denyEverythingElse(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().denyAll());
        return http.build();
    }
}
