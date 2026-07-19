package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventStore;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.ZoneOffset;
import java.util.UUID;

@Repository
public class PostgresAuditEventStore implements AuditEventStore {

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private final com.svedentsov.qa.audit.application.AuditEventFactory eventFactory;

    public PostgresAuditEventStore(
            DatabaseClient databaseClient,
            ObjectMapper objectMapper,
            com.svedentsov.qa.audit.application.AuditEventFactory eventFactory
    ) {
        this.databaseClient = databaseClient;
        this.objectMapper = objectMapper;
        this.eventFactory = eventFactory;
    }

    @Override
    public Mono<Void> append(AuditEventEnvelope event) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                INSERT INTO audit_events (
                    event_id, event_type, schema_version, category,
                    occurred_at, observed_at, recorded_at, environment,
                    action, outcome, severity, summary_code, reason_code, diagnostic_ref,
                    actor_type, actor_id, actor_display_snapshot,
                    initiator_type, initiator_id, initiator_display_snapshot,
                    parent_actor_type, parent_actor_id, parent_actor_display_snapshot,
                    impersonator_user_id, auth_type, token_fingerprint, remote_address, user_agent,
                    target_type, target_id, target_display_snapshot,
                    tenant_id, project_id, resource_scope_type, resource_scope_id,
                    request_id, correlation_id, causation_event_id,
                    trace_id, span_id, parent_span_id,
                    session_id, branch_id, turn_id, task_id, run_id, execution_id,
                    workspace_id, tool_call_id, parent_run_id,
                    source_system, source_record_type, source_record_id, source_sequence, provenance,
                    changes, metadata, data_classification, redaction_status, retention_class,
                    canonical_payload, integrity_hash
                ) VALUES (
                    :eventId, :eventType, :schemaVersion, :category,
                    :occurredAt, :observedAt, :recordedAt, :environment,
                    :action, :outcome, :severity, :summaryCode, :reasonCode, :diagnosticRef,
                    :actorType, :actorId, :actorDisplay,
                    :initiatorType, :initiatorId, :initiatorDisplay,
                    :parentActorType, :parentActorId, :parentActorDisplay,
                    :impersonatorUserId, :authType, :tokenFingerprint, :remoteAddress, :userAgent,
                    :targetType, :targetId, :targetDisplay,
                    :tenantId, :projectId, :scopeType, :scopeId,
                    :requestId, :correlationId, :causationEventId,
                    :traceId, :spanId, :parentSpanId,
                    :sessionId, :branchId, :turnId, :taskId, :runId, :executionId,
                    :workspaceId, :toolCallId, :parentRunId,
                    :sourceSystem, :sourceRecordType, :sourceRecordId, :sourceSequence, :provenance,
                    CAST(:changes AS jsonb), CAST(:metadata AS jsonb),
                    :classification, :redactionStatus, :retentionClass, :canonicalPayload, :integrityHash
                )
                ON CONFLICT ON CONSTRAINT uq_audit_events_source_identity DO NOTHING
                """)
                .bind("eventId", event.eventId())
                .bind("eventType", event.eventType())
                .bind("schemaVersion", event.schemaVersion())
                .bind("category", event.category().name())
                .bind("occurredAt", event.occurredAt().atOffset(ZoneOffset.UTC))
                .bind("observedAt", event.observedAt().atOffset(ZoneOffset.UTC))
                .bind("recordedAt", event.recordedAt().atOffset(ZoneOffset.UTC))
                .bind("environment", event.environment())
                .bind("action", event.action())
                .bind("outcome", event.outcome().name())
                .bind("severity", event.severity().name())
                .bind("summaryCode", event.summaryCode())
                .bind("actorType", event.actor().type().name())
                .bind("actorId", event.actor().id())
                .bind("scopeType", event.scope().type().name())
                .bind("sourceSystem", event.source().system())
                .bind("sourceRecordType", event.source().recordType())
                .bind("sourceRecordId", event.source().recordId())
                .bind("sourceSequence", event.source().sequence())
                .bind("provenance", event.source().provenance().name())
                .bind("changes", json(event.changes(), "changes"))
                .bind("metadata", json(event.metadata(), "metadata"))
                .bind("classification", event.dataClassification().name())
                .bind("redactionStatus", event.redactionStatus().name())
                .bind("retentionClass", event.retentionClass())
                .bind("canonicalPayload", eventFactory.integrityPayload(event))
                .bind("integrityHash", event.integrityHash());

        spec = bindNullable(spec, "reasonCode", event.reasonCode(), String.class);
        spec = bindNullable(spec, "diagnosticRef", event.diagnosticRef(), String.class);
        spec = bindNullable(spec, "actorDisplay", event.actor().displaySnapshot(), String.class);
        spec = bindPrincipal(spec, "initiator", event.initiator());
        spec = bindPrincipal(spec, "parentActor", event.parentActor());
        spec = bindNullable(spec, "impersonatorUserId", event.impersonatorUserId(), UUID.class);
        spec = bindNullable(spec, "authType", event.authType(), String.class);
        spec = bindNullable(spec, "tokenFingerprint", event.tokenFingerprint(), String.class);
        spec = bindNullable(spec, "remoteAddress", event.remoteAddress(), String.class);
        spec = bindNullable(spec, "userAgent", event.userAgent(), String.class);
        spec = bindNullable(spec, "targetType", event.target().type(), String.class);
        spec = bindNullable(spec, "targetId", event.target().id(), String.class);
        spec = bindNullable(spec, "targetDisplay", event.target().displaySnapshot(), String.class);
        spec = bindNullable(spec, "tenantId", event.scope().tenantId(), UUID.class);
        spec = bindNullable(spec, "projectId", event.scope().projectId(), UUID.class);
        spec = bindNullable(spec, "scopeId", event.scope().id(), String.class);
        spec = bindNullable(spec, "requestId", event.correlation().requestId(), String.class);
        spec = bindNullable(spec, "correlationId", event.correlation().correlationId(), String.class);
        spec = bindNullable(spec, "causationEventId", event.correlation().causationEventId(), UUID.class);
        spec = bindNullable(spec, "traceId", event.correlation().traceId(), String.class);
        spec = bindNullable(spec, "spanId", event.correlation().spanId(), String.class);
        spec = bindNullable(spec, "parentSpanId", event.correlation().parentSpanId(), String.class);
        spec = bindNullable(spec, "sessionId", event.correlation().sessionId(), UUID.class);
        spec = bindNullable(spec, "branchId", event.correlation().branchId(), UUID.class);
        spec = bindNullable(spec, "turnId", event.correlation().turnId(), UUID.class);
        spec = bindNullable(spec, "taskId", event.correlation().taskId(), UUID.class);
        spec = bindNullable(spec, "runId", event.correlation().runId(), UUID.class);
        spec = bindNullable(spec, "executionId", event.correlation().executionId(), UUID.class);
        spec = bindNullable(spec, "workspaceId", event.correlation().workspaceId(), UUID.class);
        spec = bindNullable(spec, "toolCallId", event.correlation().toolCallId(), UUID.class);
        spec = bindNullable(spec, "parentRunId", event.correlation().parentRunId(), UUID.class);

        return spec.fetch().rowsUpdated()
                .flatMap(updated -> updated == 1L ? Mono.empty() : verifyIdempotentReplay(event));
    }

    private Mono<Void> verifyIdempotentReplay(AuditEventEnvelope event) {
        return databaseClient.sql("""
                        SELECT integrity_hash
                          FROM audit_events
                         WHERE source_system = :sourceSystem
                           AND source_record_type = :sourceRecordType
                           AND source_record_id = :sourceRecordId
                           AND source_sequence = :sourceSequence
                        """)
                .bind("sourceSystem", event.source().system())
                .bind("sourceRecordType", event.source().recordType())
                .bind("sourceRecordId", event.source().recordId())
                .bind("sourceSequence", event.source().sequence())
                .map((row, metadata) -> row.get("integrity_hash", String.class))
                .one()
                .switchIfEmpty(Mono.error(new AuditSourceConflictException(
                        "Audit source identity conflicted without a persisted row"
                )))
                .flatMap(existingHash -> event.integrityHash().equals(existingHash == null ? null : existingHash.trim())
                        ? Mono.empty()
                        : Mono.error(new AuditSourceConflictException(
                                "Audit source identity was reused with different canonical content"
                        )));
    }

    private DatabaseClient.GenericExecuteSpec bindPrincipal(
            DatabaseClient.GenericExecuteSpec spec,
            String prefix,
            AuditPrincipal principal
    ) {
        spec = bindNullable(spec, prefix + "Type", principal == null ? null : principal.type().name(), String.class);
        spec = bindNullable(spec, prefix + "Id", principal == null ? null : principal.id(), String.class);
        return bindNullable(spec, prefix + "Display", principal == null ? null : principal.displaySnapshot(), String.class);
    }

    private String json(Object value, String field) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize Audit " + field, exception);
        }
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }
}
