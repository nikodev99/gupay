package com.globalunderscore.gupay.payment;

import com.globalunderscore.gupay.platform.error.ApiException;
import com.globalunderscore.gupay.platform.money.CurrencyRules;
import com.globalunderscore.gupay.platform.net.OutboundUrlPolicy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Validation and derivation rules of payment intents, without persistence. */
public final class IntentRules {

    public static final int MAX_METADATA_ENTRIES = 10;
    public static final int MAX_METADATA_BYTES = 2048;
    public static final Duration MIN_TTL = Duration.ofMinutes(5);
    public static final Duration MAX_TTL = Duration.ofHours(24);

    private static final Pattern REFERENCE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/#-]{0,99}");
    private static final Pattern METADATA_KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,39}");
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,100}");

    private IntentRules() {
    }

    public static void validateIdempotencyKey(String key) {
        if (key == null || !IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw ApiException.badRequest("idempotency_key_required",
                    "Header Idempotency-Key is required: 8-100 characters among letters, digits and . _ : -");
        }
    }

    public static void validateCreation(ApiException.Validation v, String externalReference, long amountMinor, String currency,
                                        String country, String description, String customerReference, String customerName,
                                        Map<String, String> metadata) {
        v.require(externalReference != null && REFERENCE.matcher(externalReference).matches(), "externalReference", "invalid",
                "1-100 characters: letters, digits and . _ : / # -");
        v.require(amountMinor > 0, "amountMinor", "must_be_positive", "The amount must be positive (minor units)");
        v.require(CurrencyRules.isValid(currency), "currency", "invalid", "ISO 4217 code expected, e.g. XAF");
        v.require(country != null && country.matches("[A-Z]{3}"), "country", "invalid", "ISO 3166-1 alpha-3 code expected, e.g. COG");
        v.require(description != null && !description.isBlank() && description.length() <= 140
                && description.chars().noneMatch(Character::isISOControl), "description", "invalid", "1-140 printable characters");
        v.require(customerReference != null && REFERENCE.matcher(customerReference).matches(), "customer.reference", "invalid",
                "1-100 characters: letters, digits and . _ : / # -");
        v.require(customerName == null || (customerName.length() <= 120 && customerName.chars().noneMatch(Character::isISOControl)),
                "customer.name", "invalid", "At most 120 printable characters");
        validateMetadata(v, metadata);
    }

    static void validateMetadata(ApiException.Validation v, Map<String, String> metadata) {
        if (metadata == null) {
            return;
        }
        v.require(metadata.size() <= MAX_METADATA_ENTRIES, "metadata", "too_many_entries", "At most 10 entries");
        int bytes = 0;
        for (Map.Entry<String, String> e : metadata.entrySet()) {
            v.require(METADATA_KEY.matcher(e.getKey()).matches(), "metadata." + e.getKey(), "invalid_key",
                    "Keys: a letter then letters, digits or _, at most 40");
            v.require(e.getValue() != null && e.getValue().length() <= 200, "metadata." + e.getKey(), "invalid_value",
                    "Values: text of at most 200 characters");
            bytes += e.getKey().getBytes(StandardCharsets.UTF_8).length
                    + (e.getValue() == null ? 0 : e.getValue().getBytes(StandardCharsets.UTF_8).length);
        }
        v.require(bytes <= MAX_METADATA_BYTES, "metadata", "too_large", "At most 2 KB of metadata; never put personal data in it");
    }

    /** Lifetime of the checkout link, bounded. */
    public static Duration ttl(Integer expiresInMinutes, Duration defaultTtl) {
        Duration ttl = expiresInMinutes == null ? defaultTtl : Duration.ofMinutes(expiresInMinutes);
        if (ttl.compareTo(MIN_TTL) < 0 || ttl.compareTo(MAX_TTL) > 0) {
            throw new ApiException(422, "validation_failed", "The request is invalid",
                    java.util.List.of(new ApiException.FieldError("expiresInMinutes", "out_of_range", "Between 5 and 1440 minutes")),
                    Map.of());
        }
        return ttl;
    }

    /** A return/cancel URL must point to an origin registered for the application (no open redirect). */
    public static void validateReturnUrl(ApiException.Validation v, String field, String url, Set<String> allowedOrigins) {
        if (url == null) {
            return;
        }
        String origin = OutboundUrlPolicy.originOf(url);
        boolean ok = url.length() <= 500 && origin != null && allowedOrigins.contains(origin)
                && (origin.startsWith("https://") || origin.startsWith("http://localhost"));
        v.require(ok, field, "origin_not_allowed", "The URL must start with an origin registered for this application");
    }

    /** Intent status after the attempt of that intent reached {@code attempt}. */
    public static PaymentStatus afterAttempt(AttemptStatus attempt, int attemptsUsed, int maxAttempts, Instant now, Instant expiresAt) {
        return switch (attempt) {
            case SUCCEEDED -> PaymentStatus.SUCCEEDED;
            case SUBMITTED -> PaymentStatus.REQUIRES_CUSTOMER_ACTION;
            case CREATED, PROCESSING, IN_RECONCILIATION, UNKNOWN, NEEDS_ATTENTION -> PaymentStatus.PENDING;
            case FAILED -> !now.isBefore(expiresAt) ? PaymentStatus.EXPIRED
                    : attemptsUsed >= maxAttempts ? PaymentStatus.FAILED : PaymentStatus.CREATED;
        };
    }
}
