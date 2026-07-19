package com.svedentsov.qa.audit.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import org.springframework.stereotype.Component;

@Component
public final class AuditFieldPolicy {

    public JsonNode changes(AuditQueryEvent event) {
        return ordinaryEvidenceAllowed(event) && event.changes() != null
                ? event.changes().deepCopy()
                : JsonNodeFactory.instance.arrayNode();
    }

    public JsonNode metadata(AuditQueryEvent event) {
        return ordinaryEvidenceAllowed(event) && event.metadata() != null
                ? event.metadata().deepCopy()
                : JsonNodeFactory.instance.objectNode();
    }

    public boolean restrictedFieldsOmitted(AuditQueryEvent event) {
        return !ordinaryEvidenceAllowed(event);
    }

    public JsonNode sensitiveChanges(AuditQueryEvent event) {
        return event.changes() == null
                ? JsonNodeFactory.instance.arrayNode()
                : event.changes().deepCopy();
    }

    public JsonNode sensitiveMetadata(AuditQueryEvent event) {
        return event.metadata() == null
                ? JsonNodeFactory.instance.objectNode()
                : event.metadata().deepCopy();
    }

    private boolean ordinaryEvidenceAllowed(AuditQueryEvent event) {
        return "INTERNAL".equals(event.dataClassification());
    }
}
