package com.svedentsov.qa.audit.infrastructure;

public class AuditOutboxConflictException extends RuntimeException {

    public AuditOutboxConflictException(String message) {
        super(message);
    }
}
