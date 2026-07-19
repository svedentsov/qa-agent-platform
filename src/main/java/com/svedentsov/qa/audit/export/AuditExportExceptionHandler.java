package com.svedentsov.qa.audit.export;

import com.svedentsov.qa.audit.query.AuditQueryException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.UUID;

@RestControllerAdvice(assignableTypes = AuditExportController.class)
public final class AuditExportExceptionHandler {

    @ExceptionHandler(AuditExportException.class)
    public ResponseEntity<AuditExportApiDtos.ErrorResponse> exportError(AuditExportException error) {
        return ResponseEntity.status(error.status())
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(body(error.code(), error.getMessage()));
    }

    @ExceptionHandler(AuditQueryException.class)
    public ResponseEntity<AuditExportApiDtos.ErrorResponse> queryError(AuditQueryException error) {
        return ResponseEntity.status(error.status())
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(body(error.code(), error.getMessage()));
    }

    private AuditExportApiDtos.ErrorResponse body(String code, String message) {
        return new AuditExportApiDtos.ErrorResponse(
                code, message, "audit-export-" + UUID.randomUUID(), Instant.now()
        );
    }
}
