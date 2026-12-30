package com.globalunderscore.gupay.client;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * Minimal client of the GU Pay application API. Thread-safe. Create once with the API key from configuration
 * (never in source code, never sent to a browser or a mobile app).
 *
 * <pre>
 * var client = new GuPayClient(URI.create("https://pay.globalunderscore.com"), System.getenv("GUPAY_API_KEY"), codec);
 * PaymentIntent intent = client.createPaymentIntent(request, "invoice-" + invoiceId);   // same key on every retry
 * redirect(intent.checkoutUrl());
 * </pre>
 * The redirect back to your site proves nothing: activate the subscription only on a verified payment.succeeded
 * webhook (or after {@link #getPaymentIntent} returns SUCCEEDED).
 */
public final class GuPayClient {

    private final URI baseUrl;
    private final String apiKey;
    private final JsonCodec json;
    private final HttpClient http;
    private final Duration timeout;

    public GuPayClient(URI baseUrl, String apiKey, JsonCodec json) {
        this(baseUrl, apiKey, json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build(), Duration.ofSeconds(20));
    }

    public GuPayClient(URI baseUrl, String apiKey, JsonCodec json, HttpClient http, Duration timeout) {
        if (apiKey == null || !apiKey.startsWith("gup_")) {
            throw new IllegalArgumentException("a GU Pay API key (gup_...) is required");
        }
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.json = json;
        this.http = http;
        this.timeout = timeout;
    }

    /**
     * @param idempotencyKey stable per invoice/order attempt, e.g. "invoice-FMS-2026-000042"; reuse it on retries
     */
    public GuPayModels.PaymentIntent createPaymentIntent(GuPayModels.CreatePaymentIntent request, String idempotencyKey) {
        return send(post("/v1/payment-intents", request, idempotencyKey), GuPayModels.PaymentIntent.class);
    }

    public GuPayModels.PaymentIntent getPaymentIntent(UUID id) {
        return send(get("/v1/payment-intents/" + id), GuPayModels.PaymentIntent.class);
    }

    public GuPayModels.PaymentList findByReference(String externalReference) {
        return send(get("/v1/payment-intents?externalReference=" + URLEncoder.encode(externalReference, StandardCharsets.UTF_8)),
                GuPayModels.PaymentList.class);
    }

    public GuPayModels.Refund createRefund(GuPayModels.CreateRefund request, String idempotencyKey) {
        return send(post("/v1/refunds", request, idempotencyKey), GuPayModels.Refund.class);
    }

    public GuPayModels.Refund getRefund(UUID id) {
        return send(get("/v1/refunds/" + id), GuPayModels.Refund.class);
    }

    private HttpRequest.Builder get(String path) {
        return base(path).GET();
    }

    private HttpRequest.Builder post(String path, Object body, String idempotencyKey) {
        return base(path).header("Content-Type", "application/json").header("Idempotency-Key", idempotencyKey)
                .POST(HttpRequest.BodyPublishers.ofString(json.write(body), StandardCharsets.UTF_8));
    }

    private HttpRequest.Builder base(String path) {
        return HttpRequest.newBuilder(baseUrl.resolve(path)).timeout(timeout)
                .header("Authorization", "Bearer " + apiKey).header("Accept", "application/json");
    }

    private <T> T send(HttpRequest.Builder request, Class<T> type) {
        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new GuPayApiException(0, "network_error", "GU Pay unreachable: " + e.getClass().getSimpleName(), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GuPayApiException(0, "interrupted", "interrupted", null);
        }
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return json.read(response.body(), type);
        }
        String code = "http_" + response.statusCode();
        String message = "GU Pay answered HTTP " + response.statusCode();
        try {
            GuPayModels.Problem problem = json.read(response.body(), GuPayModels.Problem.class);
            if (problem != null && problem.code() != null) {
                code = problem.code();
                message = problem.detail() == null ? message : problem.detail();
            }
        } catch (RuntimeException e) {
            // not a problem document
        }
        throw new GuPayApiException(response.statusCode(), code, message, response.body());
    }
}
