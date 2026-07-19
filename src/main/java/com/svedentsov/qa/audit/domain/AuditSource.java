package com.svedentsov.qa.audit.domain;

public record AuditSource(
        String system,
        String recordType,
        String recordId,
        long sequence,
        AuditProvenance provenance
) {
}
