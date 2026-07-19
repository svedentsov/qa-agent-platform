package com.svedentsov.qa.audit.export;

public enum AuditExportFormat {
    CSV("text/csv; charset=UTF-8", "csv"),
    JSON("application/json; charset=UTF-8", "json");

    private final String contentType;
    private final String extension;

    AuditExportFormat(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    public String contentType() {
        return contentType;
    }

    public String extension() {
        return extension;
    }
}
