package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDefinition;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.AuditValidationException;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class AuditEventValidator {

    private static final Pattern EVENT_TYPE = Pattern.compile("[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*){2,}");
    private static final Pattern TRACE_ID = Pattern.compile("[0-9a-fA-F]{32}");
    private static final Pattern SPAN_ID = Pattern.compile("[0-9a-fA-F]{16}");
    private static final Pattern MACHINE_CODE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}");
    private static final Pattern AUTH_TYPE = Pattern.compile("[a-z][a-z0-9_-]{0,39}");
    private static final Pattern TOKEN_FINGERPRINT = Pattern.compile("[0-9a-fA-F]{16,64}");
    private static final Pattern REMOTE_ADDRESS = Pattern.compile("(?:[0-9a-fA-F:.]{2,64}|unknown)");
    private static final Pattern SOURCE_SYSTEM = Pattern.compile("[a-z][a-z0-9_-]{0,79}");
    private static final Pattern SOURCE_RECORD_TYPE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}");
    private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001F\\u007F]");

    public void validate(
            AuditEventDraft draft,
            TrustedAuditContext context,
            AuditEventDefinition definition
    ) {
        required(draft, "draft");
        required(context, "trustedContext");
        required(definition, "definition");
        text(draft.eventType(), "eventType", 160);
        if (!EVENT_TYPE.matcher(draft.eventType()).matches()) {
            fail("AUDIT_EVENT_TYPE_INVALID", "eventType must use stable domain.object.action form");
        }
        if (!definition.eventType().equals(draft.eventType())) {
            fail("AUDIT_EVENT_TYPE_MISMATCH", "Catalog definition does not match draft eventType");
        }
        if (draft.schemaVersion() != definition.schemaVersion()) {
            fail("AUDIT_SCHEMA_VERSION_UNSUPPORTED", "Unsupported schema version for " + draft.eventType());
        }
        required(draft.occurredAt(), "occurredAt");
        required(draft.outcome(), "outcome");
        machineCode(draft.reasonCode(), "reasonCode");
        safeDiagnosticRef(draft.diagnosticRef());

        principal(context.actor(), "actor", true);
        if (context.actor().type() == AuditActorType.AGENT && context.initiator() == null) {
            fail("AUDIT_AGENT_INITIATOR_REQUIRED", "Agent events require an explicit trusted initiator");
        }
        principal(context.initiator(), "initiator", false);
        principal(context.parentActor(), "parentActor", false);
        patternOptional(context.authType(), "authType", AUTH_TYPE);
        patternOptional(context.tokenFingerprint(), "tokenFingerprint", TOKEN_FINGERPRINT);
        patternOptional(context.remoteAddress(), "remoteAddress", REMOTE_ADDRESS);
        textOptional(context.userAgent(), "userAgent", 512);

        scope(context.scope());
        correlation(context.correlation());
        target(draft.target());
        source(draft.source());
        metadata(draft.metadata(), definition);
    }

    private void principal(AuditPrincipal principal, String name, boolean required) {
        if (principal == null) {
            if (required) {
                fail("AUDIT_PRINCIPAL_REQUIRED", name + " is required");
            }
            return;
        }
        required(principal.type(), name + ".type");
        text(principal.id(), name + ".id", 200);
        textOptional(principal.displaySnapshot(), name + ".displaySnapshot", 255);
    }

    private void scope(AuditResourceScope scope) {
        required(scope, "scope");
        required(scope.type(), "scope.type");
        if (scope.type() == AuditScopeType.INSTANCE) {
            if (hasText(scope.id())) {
                fail("AUDIT_SCOPE_INVALID", "INSTANCE scope must not have scope.id");
            }
        } else {
            text(scope.id(), "scope.id", 200);
        }
        if (scope.type() == AuditScopeType.PROJECT && scope.projectId() == null) {
            fail("AUDIT_PROJECT_SCOPE_INVALID", "PROJECT scope requires projectId");
        }
        if (scope.type() == AuditScopeType.TENANT && scope.tenantId() == null) {
            fail("AUDIT_TENANT_SCOPE_INVALID", "TENANT scope requires tenantId");
        }
    }

    private void target(AuditTarget target) {
        required(target, "target");
        boolean any = hasText(target.type()) || hasText(target.id()) || hasText(target.displaySnapshot());
        if (!any) {
            return;
        }
        text(target.type(), "target.type", 100);
        text(target.id(), "target.id", 200);
        textOptional(target.displaySnapshot(), "target.displaySnapshot", 255);
    }

    private void source(AuditSource source) {
        required(source, "source");
        pattern(source.system(), "source.system", SOURCE_SYSTEM);
        pattern(source.recordType(), "source.recordType", SOURCE_RECORD_TYPE);
        text(source.recordId(), "source.recordId", 200);
        if (source.sequence() < 0) {
            fail("AUDIT_SOURCE_SEQUENCE_INVALID", "source.sequence must be zero or positive");
        }
        required(source.provenance(), "source.provenance");
    }

    private void correlation(AuditCorrelation correlation) {
        required(correlation, "correlation");
        textOptional(correlation.requestId(), "correlation.requestId", 100);
        textOptional(correlation.correlationId(), "correlation.correlationId", 100);
        if (hasText(correlation.traceId()) && !TRACE_ID.matcher(correlation.traceId()).matches()) {
            fail("AUDIT_TRACE_ID_INVALID", "traceId must be a 32-character hexadecimal value");
        }
        if (hasText(correlation.spanId()) && !SPAN_ID.matcher(correlation.spanId()).matches()) {
            fail("AUDIT_SPAN_ID_INVALID", "spanId must be a 16-character hexadecimal value");
        }
        if (hasText(correlation.parentSpanId()) && !SPAN_ID.matcher(correlation.parentSpanId()).matches()) {
            fail("AUDIT_PARENT_SPAN_ID_INVALID", "parentSpanId must be a 16-character hexadecimal value");
        }
    }

    private void metadata(Map<String, Object> metadata, AuditEventDefinition definition) {
        Set<String> keys = metadata == null ? Set.of() : metadata.keySet();
        if (!keys.containsAll(definition.requiredMetadataKeys())) {
            Set<String> missing = new java.util.LinkedHashSet<>(definition.requiredMetadataKeys());
            missing.removeAll(keys);
            fail("AUDIT_METADATA_REQUIRED", "Missing required metadata keys: " + missing);
        }
        Set<String> unknown = new java.util.LinkedHashSet<>(keys);
        unknown.removeAll(definition.allowedMetadataKeys());
        if (!unknown.isEmpty()) {
            fail("AUDIT_METADATA_NOT_ALLOWED", "Metadata keys are not allowed for event: " + unknown);
        }
    }

    private void text(String value, String field, int maxLength) {
        if (!hasText(value)) {
            fail("AUDIT_FIELD_REQUIRED", field + " is required");
        }
        if (!value.equals(value.trim()) || value.length() > maxLength
                || CONTROL_CHARACTER.matcher(value).find()) {
            fail("AUDIT_FIELD_INVALID", field + " is not normalized or exceeds " + maxLength + " characters");
        }
    }

    private void machineCode(String value, String field) {
        patternOptional(value, field, MACHINE_CODE);
    }

    private void safeDiagnosticRef(String value) {
        if (value == null) {
            return;
        }
        text(value, "diagnosticRef", 160);
        String redacted = com.svedentsov.qa.shared.privacy.SensitiveValueRedactor.redactText(value);
        if (!value.equals(redacted)) {
            fail("AUDIT_DIAGNOSTIC_REF_UNSAFE", "diagnosticRef must not contain secret material");
        }
    }

    private void patternOptional(String value, String field, Pattern pattern) {
        if (value != null) {
            pattern(value, field, pattern);
        }
    }

    private void pattern(String value, String field, Pattern pattern) {
        text(value, field, Math.max(1, value == null ? 1 : value.length()));
        if (!pattern.matcher(value).matches()) {
            fail("AUDIT_FIELD_INVALID", field + " has an invalid format");
        }
    }

    private void textOptional(String value, String field, int maxLength) {
        if (value != null) {
            text(value, field, maxLength);
        }
    }

    private void required(Object value, String field) {
        if (value == null) {
            fail("AUDIT_FIELD_REQUIRED", field + " is required");
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private void fail(String code, String message) {
        throw new AuditValidationException(code, message);
    }
}
