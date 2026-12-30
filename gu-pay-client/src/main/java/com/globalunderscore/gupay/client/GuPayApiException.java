package com.globalunderscore.gupay.client;

/** GU Pay answered with an error. {@code code} is stable (e.g. payment_already_open, idempotency_key_reused). */
public class GuPayApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int status;
    private final String code;
    private final String body;

    public GuPayApiException(int status, String code, String message, String body) {
        super(message);
        this.status = status;
        this.code = code;
        this.body = body;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    /** Full problem body (for "errors" or "existingPaymentId"). */
    public String body() {
        return body;
    }

    /** Network failure or 5xx: the request may or may not have been processed; retry with the same Idempotency-Key. */
    public boolean retryable() {
        return status == 0 || status >= 500 || status == 429;
    }
}
