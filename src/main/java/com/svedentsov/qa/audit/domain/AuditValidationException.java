package com.svedentsov.qa.audit.domain;

public class AuditValidationException extends IllegalArgumentException {

    private final String code;

    public AuditValidationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
