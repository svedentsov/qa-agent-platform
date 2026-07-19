package com.svedentsov.qa.audit.domain;

import java.util.Set;

public record AuditEventDefinition(
        String eventType,
        short schemaVersion,
        AuditCategory category,
        String action,
        AuditSeverity severity,
        String summaryCode,
        AuditDataClassification dataClassification,
        String retentionClass,
        Set<String> requiredMetadataKeys,
        Set<String> allowedMetadataKeys,
        Set<String> allowedChangeFields
) {

    public AuditEventDefinition {
        requiredMetadataKeys = Set.copyOf(requiredMetadataKeys == null ? Set.of() : requiredMetadataKeys);
        allowedMetadataKeys = Set.copyOf(allowedMetadataKeys == null ? Set.of() : allowedMetadataKeys);
        allowedChangeFields = Set.copyOf(allowedChangeFields == null ? Set.of() : allowedChangeFields);
    }
}
