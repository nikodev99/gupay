package com.globalunderscore.gupay.config;

import java.net.http.HttpClient;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

import com.globalunderscore.gupay.payment.AttemptResolver;
import com.globalunderscore.gupay.platform.crypto.KeyedHasher;
import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.platform.net.OutboundUrlPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class CoreBeans {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    SecretCipher secretCipher(GuPayProperties props) {
        Map<Integer, String> keys = new HashMap<>();
        props.security().encryptionKeys().forEach((no, key) -> {
            if (key != null && !key.isBlank()) {
                keys.put(Integer.parseInt(no), key);
            }
        });
        return new SecretCipher(keys, props.security().activeEncryptionKey());
    }

    @Bean
    KeyedHasher keyedHasher(GuPayProperties props) {
        return new KeyedHasher(props.security().hashingKey());
    }

    @Bean
    OutboundUrlPolicy outboundUrlPolicy(GuPayProperties props) {
        var w = props.webhooks();
        return new OutboundUrlPolicy(w.allowedHostSuffixes(), w.allowInsecureLocalhost(), w.allowPrivateAddresses());
    }

    @Bean
    AttemptResolver attemptResolver(GuPayProperties props) {
        return new AttemptResolver(props.checkout().notFoundGrace());
    }

    /** One HTTP client for providers and webhooks: no redirects (SSRF), HTTP/1.1 for predictable proxies. */
    @Bean
    HttpClient outboundHttpClient(GuPayProperties props) {
        return HttpClient.newBuilder()
                .connectTimeout(props.webhooks().connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }
}
