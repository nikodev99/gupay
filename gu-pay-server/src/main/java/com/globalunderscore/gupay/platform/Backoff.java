package com.globalunderscore.gupay.platform;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Retry and status-check schedules. */
public final class Backoff {

    /** Status checks of a provider transaction after submission (callbacks usually arrive first). */
    private static final List<Duration> STATUS_CHECKS = List.of(
            Duration.ofSeconds(45), Duration.ofMinutes(2), Duration.ofMinutes(5), Duration.ofMinutes(10),
            Duration.ofMinutes(15), Duration.ofMinutes(30));

    /** Application webhook deliveries: about 3.5 days in total before FAILED. */
    private static final List<Duration> WEBHOOK = List.of(
            Duration.ZERO, Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(10), Duration.ofMinutes(30),
            Duration.ofHours(1), Duration.ofHours(2), Duration.ofHours(4), Duration.ofHours(8), Duration.ofHours(12),
            Duration.ofHours(24), Duration.ofHours(24));

    private Backoff() {
    }

    /** Delay before the next status check, given how many were done and how old the transaction is. */
    public static Duration nextStatusCheck(int checksDone, Duration age) {
        if (age.compareTo(Duration.ofHours(24)) > 0) {
            return Duration.ofHours(3);
        }
        return STATUS_CHECKS.get(Math.min(checksDone, STATUS_CHECKS.size() - 1));
    }

    public static int maxWebhookAttempts() {
        return WEBHOOK.size();
    }

    /**
     * Delay before webhook attempt number {@code attemptNo} (1-based), with ±20 % jitter so a recovering application
     * is not hit by every retry at once. Empty when no attempt is left.
     */
    public static java.util.Optional<Duration> webhookDelay(int attemptNo) {
        if (attemptNo < 1 || attemptNo > WEBHOOK.size()) {
            return java.util.Optional.empty();
        }
        Duration base = WEBHOOK.get(attemptNo - 1);
        if (base.isZero()) {
            return java.util.Optional.of(base);
        }
        double factor = 0.8 + ThreadLocalRandom.current().nextDouble() * 0.4;
        return java.util.Optional.of(Duration.ofMillis((long) (base.toMillis() * factor)));
    }
}
