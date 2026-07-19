package com.svedentsov.qa.audit.api;

import com.svedentsov.qa.audit.query.AuditQueryException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.UUID;

@RestControllerAdvice(assignableTypes = AuditQueryController.class)
public final class AuditApiExceptionHandler {

    @ExceptionHandler(AuditQueryException.class)
    public ResponseEntity<AuditApiDtos.ErrorResponse> auditQueryError(AuditQueryException error) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(error.status())
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (error.retryAfterSeconds() != null) {
            response.header(HttpHeaders.RETRY_AFTER, error.retryAfterSeconds().toString());
        }
        return response.body(new AuditApiDtos.ErrorResponse(
                        error.code(),
                        error.getMessage(),
                        "audit-api-" + UUID.randomUUID(),
                        Instant.now()
                ));
    }
}
