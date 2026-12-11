package com.trustdesk.common;

import java.util.Map;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/** Business error with a stable machine-readable code, rendered by {@link GlobalExceptionHandler}. */
@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> details;

    public ApiException(HttpStatus status, String code, String message, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null ? Map.of() : details;
    }

    public static ApiException notFound(String what, String id) {
        return new ApiException(HttpStatus.NOT_FOUND, "not_found", what + " not found: " + id, Map.of("id", id));
    }

    public static ApiException validation(String message, Map<String, Object> details) {
        return new ApiException(HttpStatus.BAD_REQUEST, "validation_error", message, details);
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message, null);
    }

    public static ApiException guardrail(String message, Map<String, Object> details) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "guardrail_blocked", message, details);
    }

    public static ApiException aiFailure(String message) {
        return new ApiException(HttpStatus.BAD_GATEWAY, "ai_provider_error", message, null);
    }
}
