package com.globalunderscore.gupay.provider.pawapay;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.provider.PaymentProvider.ProviderUnavailableException;
import com.globalunderscore.gupay.provider.ProviderCredentials;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * HTTP access to the PawaPay Merchant API v2 (bearer token). Returns the HTTP status and the parsed body.
 * Network errors, timeouts and 5xx raise {@link ProviderUnavailableException}: the caller decides what an unknown
 * outcome means. The token is never logged.
 */
@Component
public class PawaPayClient {

    private static final Logger log = LoggerFactory.getLogger(PawaPayClient.class);

    public record Response(int status, JsonNode body) {

        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    private final HttpClient http;
    private final JsonMapper json;
    private final ProviderCredentials credentials;
    private final GuPayProperties props;

    public PawaPayClient(HttpClient http, JsonMapper json, ProviderCredentials credentials, GuPayProperties props) {
        this.http = http;
        this.json = json;
        this.credentials = credentials;
        this.props = props;
    }

    public Response get(ProviderAccountEntity account, String pathAndQuery) {
        return send(account, HttpRequest.newBuilder(uri(account, pathAndQuery)).GET(), "GET " + pathAndQuery);
    }

    public Response post(ProviderAccountEntity account, String path, JsonNode body) {
        String text = json.writeValueAsString(body);
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(account, path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(text, StandardCharsets.UTF_8));
        return send(account, request, "POST " + path);
    }

    /** Downloads a file given by PawaPay (statement download URL), without the API token. */
    public byte[] download(URI url) {
        try {
            HttpResponse<byte[]> response = http.send(HttpRequest.newBuilder(url).timeout(props.pawapay().requestTimeout()).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new ProviderUnavailableException("download failed with HTTP " + response.statusCode(), null);
            }
            return response.body();
        } catch (IOException e) {
            throw new ProviderUnavailableException("download failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderUnavailableException("interrupted", e);
        }
    }

    public JsonMapper json() {
        return json;
    }

    private Response send(ProviderAccountEntity account, HttpRequest.Builder request, String what) {
        String token = credentials.token(account);
        request.header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .timeout(props.pawapay().requestTimeout());
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            JsonNode body = parse(response.body());
            if (status >= 500) {
                log.warn("PawaPay {} answered HTTP {}", what, status);
                throw new ProviderUnavailableException("PawaPay HTTP " + status, null);
            }
            if (status == 401 || status == 403) {
                log.error("PawaPay {} refused the credentials of account {} (HTTP {})", what, account.getId(), status);
            }
            return new Response(status, body);
        } catch (IOException e) {
            log.warn("PawaPay {} failed: {}", what, e.getClass().getSimpleName());
            throw new ProviderUnavailableException("PawaPay unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderUnavailableException("interrupted", e);
        }
    }

    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return json.createObjectNode();
        }
        try {
            return json.readTree(body);
        } catch (JacksonException e) {
            return json.createObjectNode();
        }
    }

    private URI uri(ProviderAccountEntity account, String pathAndQuery) {
        String base = account.getEnvironment() == ProviderAccountEntity.Environment.PRODUCTION
                ? props.pawapay().productionBaseUrl() : props.pawapay().sandboxBaseUrl();
        return URI.create(base + pathAndQuery);
    }

    /** Text of a node, or null when missing, null or not a value. */
    static String text(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()
                || node.isObject() || node.isArray()) {
            return null;
        }

        return node.asString(null);
    }
}
