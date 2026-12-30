package com.globalunderscore.gupay.platform;

import com.globalunderscore.gupay.platform.error.ApiException;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * In-memory fixed-window limiter for the public endpoints (checkout, provider callbacks). Per instance only: the
 * reverse proxy must also limit (nginx limit_req). Windows are pruned as they expire.
 */
@Component
public class RateLimiter {

    private record Window(long startMillis, int count) {
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** @throws ApiException 429 when {@code key} made more than {@code max} calls in the last {@code windowSeconds} */
    public void check(String key, int max, int windowSeconds) {
        long now = clock.millis();
        long windowMillis = windowSeconds * 1000L;
        Window w = windows.compute(key, (k, old) -> old == null || now - old.startMillis() >= windowMillis
                ? new Window(now, 1) : new Window(old.startMillis(), old.count() + 1));
        if (w.count() > max) {
            throw new ApiException(429, "too_many_requests", "Too many requests, please wait a moment");
        }
        if (windows.size() > 50_000) {
            windows.entrySet().removeIf(e -> now - e.getValue().startMillis() >= windowMillis);
        }
    }
}
