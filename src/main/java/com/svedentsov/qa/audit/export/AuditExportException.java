package com.svedentsov.qa.audit.export;

import org.springframework.http.HttpStatus;

public final class AuditExportException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    private AuditExportException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static AuditExportException disabled() {
        return new AuditExportException(HttpStatus.NOT_FOUND, "AUDIT_EXPORT_DISABLED",
                "Audit export is disabled until its conditional security gate passes.");
    }

    public static AuditExportException invalidRequest() {
        return new AuditExportException(HttpStatus.BAD_REQUEST, "AUDIT_FILTER_INVALID",
                "Audit export request is invalid.");
    }

    public static AuditExportException limitExceeded() {
        return new AuditExportException(HttpStatus.CONFLICT, "AUDIT_EXPORT_LIMIT_EXCEEDED",
                "Audit export exceeds the configured row or byte limit.");
    }

    public static AuditExportException notFound() {
        return new AuditExportException(HttpStatus.NOT_FOUND, "AUDIT_EXPORT_NOT_FOUND",
                "Audit export job was not found.");
    }

    public static AuditExportException expired() {
        return new AuditExportException(HttpStatus.GONE, "AUDIT_EXPORT_EXPIRED",
                "Audit export artifact has expired or was already downloaded.");
    }

    public static AuditExportException notReady() {
        return new AuditExportException(HttpStatus.CONFLICT, "AUDIT_EXPORT_NOT_READY",
                "Audit export artifact is not ready for download.");
    }

    public static AuditExportException invalidDownloadToken() {
        return new AuditExportException(HttpStatus.NOT_FOUND, "AUDIT_EXPORT_NOT_FOUND",
                "Audit export job was not found.");
    }

    public static AuditExportException unavailable() {
        return new AuditExportException(HttpStatus.SERVICE_UNAVAILABLE, "AUDIT_EXPORT_UNAVAILABLE",
                "Audit export is temporarily unavailable.");
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
