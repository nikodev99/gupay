package com.globalunderscore.gupay.client;

/** The webhook must be rejected: not from GU Pay, altered, replayed too late, or malformed. */
public class GuPayWebhookException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public GuPayWebhookException(String message) {
        super(message);
    }
}
