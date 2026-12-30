package com.globalunderscore.gupay.platform.error;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Error returned to an API caller as an RFC 9457 problem: stable {@code code}, HTTP status, message,
 * optional field errors and extra properties. Messages never contain secrets or personal data.
 */
public class ApiException extends RuntimeException {

    public record FieldError(String field, String code, String message) {
    }

    private static final long serialVersionUID = 1L;

    private final int status;
    private final String code;
    private final transient List<FieldError> fieldErrors;
    private final transient Map<String, Object> properties;

    public ApiException(int status, String code, String message) {
        this(status, code, message, List.of(), Map.of());
    }

    public ApiException(int status, String code, String message, List<FieldError> fieldErrors, Map<String, Object> properties) {
        super(message);
        this.status = status;
        this.code = code;
        this.fieldErrors = List.copyOf(fieldErrors);
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public List<FieldError> fieldErrors() {
        return fieldErrors;
    }

    public Map<String, Object> properties() {
        return properties;
    }

    public static ApiException badRequest(String code, String message) {
        return new ApiException(400, code, message);
    }

    public static ApiException unauthorized(String message) {
        return new ApiException(401, "unauthorized", message);
    }

    public static ApiException forbidden(String code, String message) {
        return new ApiException(403, code, message);
    }

    public static ApiException notFound(String what) {
        return new ApiException(404, "not_found", what + " not found");
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(409, code, message);
    }

    public static ApiException unprocessable(String code, String message) {
        return new ApiException(422, code, message);
    }

    public static ApiException unavailable(String code, String message) {
        return new ApiException(503, code, message);
    }

    /** Collects field errors and throws one 422 {@code validation_failed} with all of them. */
    public static final class Validation {
        private final List<FieldError> errors = new ArrayList<>();

        public Validation require(boolean condition, String field, String code, String message) {
            if (!condition) {
                errors.add(new FieldError(field, code, message));
            }
            return this;
        }

        public boolean has(String field) {
            return errors.stream().anyMatch(e -> e.field().equals(field));
        }

        public void throwIfAny() {
            if (!errors.isEmpty()) {
                throw new ApiException(422, "validation_failed", "The request is invalid", errors, Map.of());
            }
        }
    }
}
