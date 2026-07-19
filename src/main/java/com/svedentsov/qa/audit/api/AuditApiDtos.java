package com.svedentsov.qa.audit.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.audit.domain.AuditEventDefinition;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import com.svedentsov.qa.audit.security.AuditFieldPolicy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AuditApiDtos {

    private AuditApiDtos() {
    }

    public record Principal(String type, String id, String displaySnapshot) {
    }

    public record Target(String type, String id, String displaySnapshot) {
    }

    public record TargetLink(String kind, String label, String href) {
    }

    public record ResourceScope(String type, String id, UUID tenantId, UUID projectId) {
    }

    public record Correlation(
            String requestId,
            String correlationId,
            UUID causationEventId,
            String traceId,
            UUID sessionId,
            UUID taskId,
            UUID runId,
            UUID executionId,
            UUID workspaceId,
            UUID toolCallId,
            UUID parentRunId
    ) {
    }

    public record Source(
            String system,
            String recordType,
            String recordId,
            long sequence,
            String provenance
    ) {
    }

    public record EventListItem(
            UUID eventId,
            String eventType,
            short schemaVersion,
            String category,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant occurredAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant observedAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant recordedAt,
            String environment,
            String action,
            String outcome,
            String severity,
            String summaryCode,
            String reasonCode,
            String diagnosticRef,
            Principal actor,
            Principal initiator,
            Principal parentActor,
            Target target,
            ResourceScope scope,
            Correlation correlation,
            Source source,
            String dataClassification,
            String redactionStatus,
            String retentionClass
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record EventDetail(
            EventListItem event,
            JsonNode changes,
            JsonNode metadata,
            boolean restrictedFieldsOmitted,
            TargetLink targetLink
    ) {
        public EventDetail withTargetLink(TargetLink value) {
            return new EventDetail(event, changes, metadata, restrictedFieldsOmitted, value);
        }
    }

    public record RelatedEvent(EventListItem event, String relation) {
    }

    public record RelatedEvents(List<RelatedEvent> items) {
    }

    public record FacetValue(String value, long count) {
    }

    public record Facets(
            List<FacetValue> categories,
            List<FacetValue> eventTypes,
            List<FacetValue> outcomes,
            List<FacetValue> severities,
            AppliedFilters appliedFilters
    ) {
    }

    public record Summary(
            long total,
            long denied,
            long failures,
            long critical,
            long agentTerminalFailures,
            long sourceLagSeconds,
            AppliedFilters appliedFilters
    ) {
    }

    public record NewEventsProbe(
            boolean hasNewEvents,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant newestRecordedAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant checkedAt
    ) {
    }

    public record EventPage(
            List<EventListItem> items,
            String nextCursor,
            boolean hasMore,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant snapshotAt,
            List<SourceHealth> sourceHealth,
            AppliedFilters appliedFilters
    ) {
    }

    public record SourceHealth(String source, String status, long lagSeconds) {
    }

    public record AppliedFilters(
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant from,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant to,
            List<String> categories,
            List<String> eventTypes,
            List<String> outcomes,
            List<String> severities,
            UUID projectId
    ) {
    }

    public record EventType(
            String eventType,
            short schemaVersion,
            String category,
            String severity,
            String summaryCode,
            String dataClassification,
            String retentionClass
    ) {
    }

    public record Capabilities(
            boolean uiEnabled,
            boolean view,
            boolean viewSensitive,
            boolean export,
            boolean administer,
            boolean instanceScopeOnly,
            int maxPageSize,
            int maxRangeDays
    ) {
    }

    public record ErrorResponse(
            String code,
            String message,
            String diagnosticReference,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant timestamp
    ) {
    }

    public static EventListItem listItem(AuditQueryEvent event) {
        return new EventListItem(
                event.eventId(), event.eventType(), event.schemaVersion(), event.category(),
                event.occurredAt(), event.observedAt(), event.recordedAt(), event.environment(),
                event.action(), event.outcome(), event.severity(), event.summaryCode(),
                event.reasonCode(), event.diagnosticRef(),
                principal(event.actorType(), event.actorId(), event.actorDisplaySnapshot()),
                principal(event.initiatorType(), event.initiatorId(), event.initiatorDisplaySnapshot()),
                principal(event.parentActorType(), event.parentActorId(), event.parentActorDisplaySnapshot()),
                event.targetType() == null ? null
                        : new Target(event.targetType(), event.targetId(), event.targetDisplaySnapshot()),
                new ResourceScope(event.resourceScopeType(), event.resourceScopeId(), event.tenantId(), event.projectId()),
                new Correlation(
                        event.requestId(), event.correlationId(), event.causationEventId(), event.traceId(),
                        event.sessionId(), event.taskId(), event.runId(), event.executionId(), event.workspaceId(),
                        event.toolCallId(), event.parentRunId()),
                new Source(event.sourceSystem(), event.sourceRecordType(), event.sourceRecordId(),
                        event.sourceSequence(), event.provenance()),
                event.dataClassification(), event.redactionStatus(), event.retentionClass()
        );
    }

    public static EventDetail detail(AuditQueryEvent event, AuditFieldPolicy policy) {
        return new EventDetail(listItem(event), policy.changes(event), policy.metadata(event),
                policy.restrictedFieldsOmitted(event), null);
    }

    public static EventDetail sensitiveDetail(AuditQueryEvent event, AuditFieldPolicy policy) {
        return new EventDetail(
                listItem(event), policy.sensitiveChanges(event), policy.sensitiveMetadata(event), false, null
        );
    }

    public static AppliedFilters applied(AuditQueryFilter filter) {
        return new AppliedFilters(filter.from(), filter.to(), filter.categories(), filter.eventTypes(),
                filter.outcomes(), filter.severities(), filter.projectId());
    }

    public static EventType eventType(AuditEventDefinition definition) {
        return new EventType(
                definition.eventType(), definition.schemaVersion(), definition.category().name(),
                definition.severity().name(), definition.summaryCode(),
                definition.dataClassification().name(), definition.retentionClass());
    }

    private static Principal principal(String type, String id, String display) {
        return type == null ? null : new Principal(type, id, display);
    }
}
