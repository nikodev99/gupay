package com.globalunderscore.gupay.webhook;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.platform.net.OutboundUrlPolicy;
import com.globalunderscore.gupay.webhook.WebhookAttemptEntity.Outcome;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Sends one signed webhook. Checks the destination again at send time (registration rules and resolved addresses). */
@Component
public class WebhookSender {

    public record Result(Outcome outcome, Integer statusCode, String excerpt, String error, int durationMs) {
    }

    private final HttpClient http;
    private final OutboundUrlPolicy policy;
    private final GuPayProperties props;

    public WebhookSender(HttpClient http, OutboundUrlPolicy policy, GuPayProperties props) {
        this.http = http;
        this.policy = policy;
        this.props = props;
    }

    public Result send(String url, String body, Map<String, String> headers) {
        long start = System.nanoTime();
        String rejected = policy.rejectRegistration(url);
        URI uri = URI.create(url);
        if (rejected == null) {
            try {
                rejected = policy.rejectResolved(Arrays.asList(InetAddress.getAllByName(uri.getHost())));
            } catch (IOException e) {
                return new Result(Outcome.NETWORK_ERROR, null, null, "DNS resolution failed", elapsed(start));
            }
        }
        if (rejected != null) {
            return new Result(Outcome.BLOCKED, null, null, rejected, elapsed(start));
        }
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .timeout(props.webhooks().requestTimeout())
                .header("Content-Type", "application/json")
                .header("User-Agent", "GU-Pay-Webhooks/1")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        headers.forEach(request::header);
        try {
            HttpResponse<InputStream> response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
            String excerpt;
            try (InputStream in = response.body()) {
                excerpt = new String(in.readNBytes(500), StandardCharsets.UTF_8).replaceAll("\\p{Cntrl}", " ");
            }
            int code = response.statusCode();
            Outcome outcome = code >= 200 && code < 300 ? Outcome.SUCCESS : Outcome.HTTP_ERROR;
            return new Result(outcome, code, excerpt, outcome == Outcome.SUCCESS ? null : "HTTP " + code, elapsed(start));
        } catch (IOException e) {
            return new Result(Outcome.NETWORK_ERROR, null, null, e.getClass().getSimpleName(), elapsed(start));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(Outcome.NETWORK_ERROR, null, null, "interrupted", elapsed(start));
        }
    }

    private static int elapsed(long start) {
        return (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - start) / 1_000_000);
    }
}
