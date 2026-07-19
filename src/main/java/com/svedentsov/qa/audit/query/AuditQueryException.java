package com.svedentsov.qa.audit.query;

import org.springframework.http.HttpStatus;

public final class AuditQueryException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Long retryAfterSeconds;

    private AuditQueryException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    private AuditQueryException(HttpStatus status, String code, String message, Long retryAfterSeconds) {
        super(message);
        this.status = status;
        this.code = code;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public static AuditQueryException invalidFilter() {
        return new AuditQueryException(HttpStatus.BAD_REQUEST, "AUDIT_FILTER_INVALID",
                "Параметры фильтра аудита недопустимы.");
    }

    public static AuditQueryException invalidCursor() {
        return new AuditQueryException(HttpStatus.BAD_REQUEST, "AUDIT_CURSOR_INVALID",
                "Курсор аудита недействителен или устарел.");
    }

    public static AuditQueryException authenticationRequired() {
        return new AuditQueryException(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED",
                "Требуется аутентификация.");
    }

    public static AuditQueryException accessDenied() {
        return new AuditQueryException(HttpStatus.FORBIDDEN, "AUDIT_ACCESS_DENIED",
                "Доступ к аудиту запрещён.");
    }

    public static AuditQueryException notFound() {
        return new AuditQueryException(HttpStatus.NOT_FOUND, "AUDIT_EVENT_NOT_FOUND",
                "Событие аудита не найдено.");
    }

    public static AuditQueryException unavailable() {
        return new AuditQueryException(HttpStatus.SERVICE_UNAVAILABLE, "AUDIT_SOURCE_INCOMPLETE",
                "Источник аудита временно недоступен.");
    }

    public static AuditQueryException recentAuthenticationRequired() {
        return new AuditQueryException(HttpStatus.FORBIDDEN, "RECENT_AUTH_REQUIRED",
                "Для операции требуется недавняя повторная аутентификация.");
    }

    public static AuditQueryException rateLimited(long retryAfterSeconds) {
        return new AuditQueryException(HttpStatus.TOO_MANY_REQUESTS, "AUDIT_QUERY_RATE_LIMITED",
                "Лимит запросов к аудиту превышен.", Math.max(1, retryAfterSeconds));
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
