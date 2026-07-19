package com.svedentsov.qa.audit.infrastructure;

public class AuditSourceConflictException extends IllegalStateException {

    public AuditSourceConflictException(String message) {
        super(message);
    }
}
