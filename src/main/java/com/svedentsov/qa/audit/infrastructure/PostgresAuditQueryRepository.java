package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditFacetCount;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import com.svedentsov.qa.audit.query.AuditRelatedEvent;
import com.svedentsov.qa.audit.query.AuditSummary;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class PostgresAuditQueryRepository implements AuditQueryRepository {

    private static final String SAFE_COLUMNS = """
            event_id, event_type, schema_version, category,
            occurred_at, observed_at, recorded_at, environment,
            action, outcome, severity, summary_code, reason_code, diagnostic_ref,
            actor_type, actor_id, actor_display_snapshot,
            initiator_type, initiator_id, initiator_display_snapshot,
            parent_actor_type, parent_actor_id, parent_actor_display_snapshot,
            target_type, target_id, target_display_snapshot,
            tenant_id, project_id, resource_scope_type, resource_scope_id,
            request_id, correlation_id, causation_event_id, trace_id,
            session_id, task_id, run_id, execution_id, workspace_id, tool_call_id, parent_run_id,
            source_system, source_record_type, source_record_id, source_sequence, provenance,
            data_classification, redaction_status, retention_class
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresAuditQueryRepository(DatabaseClient database, ObjectMapper objectMapper) {
        this.database = database;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<List<AuditQueryEvent>> findPage(PageRequest request, AuditAuthorizedScope scope) {
        requireScope(scope);
        AuditQueryFilter filter = request.filter();
        FilterSql filtered = filters(filter);
        StringBuilder sql = new StringBuilder("SELECT ")
                .append(SAFE_COLUMNS)
                .append(", NULL::text AS changes_json, NULL::text AS metadata_json ")
                .append("FROM audit_events WHERE ")
                .append(filtered.where())
                .append("AND recorded_at <= :snapshotAt ");
        List<Binding> bindings = new ArrayList<>(filtered.bindings());
        bindings.add(new Binding("snapshotAt", timestamp(request.snapshotAt())));

        if (request.afterOccurredAt() != null) {
            sql.append("AND (occurred_at, event_id) < (:afterOccurredAt, :afterEventId) ");
            bindings.add(new Binding("afterOccurredAt", timestamp(request.afterOccurredAt())));
            bindings.add(new Binding("afterEventId", request.afterEventId()));
        }
        sql.append("ORDER BY occurred_at DESC, event_id DESC LIMIT :fetchSize");
        DatabaseClient.GenericExecuteSpec spec = bind(database.sql(sql.toString()), bindings);
        spec = spec.bind("fetchSize", request.fetchSize());
        return spec.map((row, metadata) -> map(row)).all().collectList();
    }

    @Override
    public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
        requireScope(scope);
        return database.sql("SELECT " + SAFE_COLUMNS + """
                        , changes::text AS changes_json, metadata::text AS metadata_json
                          FROM audit_events
                         WHERE event_id = :eventId
                        """)
                .bind("eventId", eventId)
                .map((row, metadata) -> map(row))
                .one();
    }

    @Override
    public Mono<List<AuditRelatedEvent>> findRelated(
            UUID eventId,
            int limit,
            AuditAuthorizedScope scope
    ) {
        requireScope(scope);
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("Related Audit limit must be between 1 and 100");
        }
        String sql = """
                WITH anchor AS MATERIALIZED (
                    SELECT event_id, event_type, causation_event_id, run_id, execution_id,
                           tool_call_id, parent_run_id, task_id,
                           target_type, target_id
                      FROM audit_events
                     WHERE event_id = :eventId
                ), candidate_ids AS (
                    (
                        SELECT event.event_id
                          FROM audit_events event
                         CROSS JOIN anchor
                         WHERE event.causation_event_id = anchor.event_id
                           AND event.event_id <> anchor.event_id
                         ORDER BY event.occurred_at DESC, event.event_id DESC
                         LIMIT :limit
                    )
                    UNION ALL
                    (
                        SELECT event.event_id
                          FROM audit_events event
                          CROSS JOIN anchor
                         WHERE anchor.causation_event_id IS NOT NULL
                           AND event.event_id = anchor.causation_event_id
                           AND event.event_id <> anchor.event_id
                         ORDER BY event.occurred_at DESC, event.event_id DESC
                         LIMIT :limit
                    )
                    UNION ALL
                    (
                        SELECT event.event_id
                          FROM audit_events event
                          CROSS JOIN anchor
                         WHERE anchor.parent_run_id IS NOT NULL
                           AND event.run_id = anchor.parent_run_id
                           AND event.event_id <> anchor.event_id
                         ORDER BY event.occurred_at DESC, event.event_id DESC
                         LIMIT :limit
                    )
                    UNION ALL
                    (
                        SELECT event.event_id
                          FROM audit_events event
                          CROSS JOIN anchor
                         WHERE anchor.run_id IS NOT NULL
                           AND event.parent_run_id = anchor.run_id
                           AND event.event_id <> anchor.event_id
                         ORDER BY event.occurred_at DESC, event.event_id DESC
                         LIMIT :limit
                    )
                    UNION ALL
                    (
                        SELECT event.event_id
                          FROM audit_events event
                          CROSS JOIN anchor
                         WHERE anchor.run_id IS NOT NULL
                           AND event.run_id = anchor.run_id
                           AND event.event_id <> anchor.event_id
                         ORDER BY event.occurred_at DESC, event.event_id DESC
                         LIMIT :limit
                    )
                    UNION ALL
                    (
                        SELECT event.event_id
                          FROM audit_events event
                          CROSS JOIN anchor
                         WHERE anchor.execution_id IS NOT NULL
                           AND event.execution_id = anchor.execution_id
                           AND event.event_id <> anchor.event_id
                         ORDER BY event.occurred_at DESC, event.event_id DESC
                         LIMIT :limit
                    )
                    UNION ALL
                    (
                        SELECT event.event_id
                          FROM audit_events event
                          CROSS JOIN anchor
                         WHERE anchor.tool_call_id IS NOT NULL
                           AND event.tool_call_id = anchor.tool_call_id
                           AND event.event_id <> anchor.event_id
                         ORDER BY event.occurred_at DESC, event.event_id DESC
                         LIMIT :limit
                    )
                    UNION ALL
                    (
                        SELECT event.event_id
                          FROM audit_events event
                          CROSS JOIN anchor
                         WHERE anchor.task_id IS NOT NULL
                           AND event.task_id = anchor.task_id
                           AND event.event_id <> anchor.event_id
                         ORDER BY event.occurred_at DESC, event.event_id DESC
                         LIMIT :limit
                    )
                    UNION ALL
                    (
                        SELECT event.event_id
                          FROM audit_events event
                          CROSS JOIN anchor
                         WHERE anchor.target_type IS NOT NULL
                           AND event.target_type = anchor.target_type
                           AND event.target_id = anchor.target_id
                           AND event.event_id <> anchor.event_id
                         ORDER BY event.occurred_at DESC, event.event_id DESC
                         LIMIT :limit
                    )
                ), deduplicated_ids AS (
                    SELECT DISTINCT event_id
                      FROM candidate_ids
                     WHERE event_id <> :eventId
                ), candidates AS (
                    SELECT event.*,
                           CASE
                               WHEN event.causation_event_id = anchor.event_id
                                 OR anchor.causation_event_id = event.event_id THEN 'CAUSED_BY'
                               WHEN (event.event_type LIKE 'agent.approval.%%'
                                  OR anchor.event_type LIKE 'agent.approval.%%')
                                AND event.run_id IS NOT NULL AND event.run_id = anchor.run_id
                                 THEN 'APPROVAL_CHAIN'
                               WHEN (event.run_id IS NOT NULL AND event.run_id = anchor.parent_run_id)
                                 OR (event.parent_run_id IS NOT NULL AND event.parent_run_id = anchor.run_id)
                                 THEN 'PARENT_CHILD_RUN'
                               WHEN event.execution_id IS NOT NULL
                                 AND event.execution_id = anchor.execution_id
                                 THEN 'SAME_EXECUTION'
                               WHEN event.tool_call_id IS NOT NULL
                                 AND event.tool_call_id = anchor.tool_call_id
                                 THEN 'SAME_TOOL_CALL'
                               WHEN event.run_id IS NOT NULL AND event.run_id = anchor.run_id
                                 THEN 'SAME_RUN'
                               WHEN event.task_id IS NOT NULL AND event.task_id = anchor.task_id
                                 THEN 'SAME_TASK'
                               ELSE 'SAME_TARGET'
                           END AS relation_reason
                      FROM deduplicated_ids ids
                      JOIN audit_events event ON event.event_id = ids.event_id
                      CROSS JOIN anchor
                )
                SELECT %s,
                       NULL::text AS changes_json,
                       NULL::text AS metadata_json,
                       relation_reason
                  FROM candidates
                 ORDER BY occurred_at DESC, event_id DESC
                 LIMIT :limit
                """.formatted(SAFE_COLUMNS);
        return database.sql(sql)
                .bind("eventId", eventId)
                .bind("limit", limit)
                .map((row, metadata) -> new AuditRelatedEvent(
                        map(row),
                        AuditRelatedEvent.Relation.valueOf(required(
                                row.get("relation_reason", String.class), "relation_reason"))
                ))
                .all()
                .collectList();
    }

    @Override
    public Mono<List<AuditFacetCount>> facets(AuditQueryFilter filter, AuditAuthorizedScope scope) {
        requireScope(scope);
        FilterSql filtered = filters(filter);
        String sql = """
                WITH filtered AS (
                    SELECT category, event_type, outcome, severity
                      FROM audit_events
                     WHERE %s
                ), values_by_dimension AS (
                    SELECT 'category' AS dimension, category AS value FROM filtered
                    UNION ALL
                    SELECT 'eventType', event_type FROM filtered
                    UNION ALL
                    SELECT 'outcome', outcome FROM filtered
                    UNION ALL
                    SELECT 'severity', severity FROM filtered
                )
                SELECT dimension, value, count(*) AS event_count
                  FROM values_by_dimension
                 GROUP BY dimension, value
                 ORDER BY dimension, event_count DESC, value
                """.formatted(filtered.where());
        DatabaseClient.GenericExecuteSpec spec = bind(database.sql(sql), filtered.bindings());
        return spec.map((row, metadata) -> new AuditFacetCount(
                        required(row.get("dimension", String.class), "dimension"),
                        required(row.get("value", String.class), "value"),
                        required(row.get("event_count", Number.class), "event_count").longValue()
                ))
                .all()
                .collectList();
    }

    @Override
    public Mono<AuditSummary> summary(AuditQueryFilter filter, AuditAuthorizedScope scope) {
        requireScope(scope);
        FilterSql filtered = filters(filter);
        String sql = """
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE outcome = 'DENIED') AS denied,
                       count(*) FILTER (WHERE outcome IN ('FAILURE', 'TIMEOUT')) AS failures,
                       count(*) FILTER (WHERE severity = 'CRITICAL') AS critical,
                       count(*) FILTER (
                           WHERE category = 'AGENT_LIFECYCLE'
                             AND event_type IN (
                                 'agent.run.failed', 'agent.run.timed_out',
                                 'agent.delegation.failed', 'agent.side_effect.failed'
                             )
                       ) AS agent_terminal_failures,
                       COALESCE(
                           GREATEST(0, extract(epoch FROM (now() - max(recorded_at)))::bigint),
                           0
                       ) AS source_lag_seconds
                  FROM audit_events
                 WHERE %s
                """.formatted(filtered.where());
        DatabaseClient.GenericExecuteSpec spec = bind(database.sql(sql), filtered.bindings());
        return spec.map((row, metadata) -> new AuditSummary(
                        number(row, "total"), number(row, "denied"), number(row, "failures"),
                        number(row, "critical"), number(row, "agent_terminal_failures"),
                        number(row, "source_lag_seconds")
                ))
                .one();
    }

    @Override
    public Mono<Instant> newestRecordedAfter(
            AuditQueryFilter filter,
            Instant sinceSnapshot,
            Instant checkedAt,
            AuditAuthorizedScope scope
    ) {
        requireScope(scope);
        FilterSql filtered = filters(filter);
        String sql = """
                SELECT recorded_at
                  FROM audit_events
                 WHERE %s
                   AND recorded_at > :sinceSnapshot
                   AND recorded_at <= :checkedAt
                 ORDER BY recorded_at DESC, event_id DESC
                 LIMIT 1
                """.formatted(filtered.where());
        List<Binding> bindings = new ArrayList<>(filtered.bindings());
        bindings.add(new Binding("sinceSnapshot", timestamp(sinceSnapshot)));
        bindings.add(new Binding("checkedAt", timestamp(checkedAt)));
        return bind(database.sql(sql), bindings)
                .map((row, metadata) -> required(row.get("recorded_at", Instant.class), "recorded_at"))
                .one();
    }

    @Override
    public Mono<Instant> latestRecordedAt(AuditAuthorizedScope scope) {
        requireScope(scope);
        return database.sql("""
                        SELECT recorded_at
                          FROM audit_events
                         ORDER BY recorded_at DESC, event_id DESC
                         LIMIT 1
                        """)
                .map((row, metadata) -> required(row.get("recorded_at", Instant.class), "recorded_at"))
                .one();
    }

    private AuditQueryEvent map(Row row) {
        Number schemaVersion = required(row.get("schema_version", Number.class), "schema_version");
        Number sequence = required(row.get("source_sequence", Number.class), "source_sequence");
        return new AuditQueryEvent(
                required(row.get("event_id", UUID.class), "event_id"),
                required(row.get("event_type", String.class), "event_type"),
                schemaVersion.shortValue(),
                required(row.get("category", String.class), "category"),
                required(row.get("occurred_at", Instant.class), "occurred_at"),
                required(row.get("observed_at", Instant.class), "observed_at"),
                required(row.get("recorded_at", Instant.class), "recorded_at"),
                required(row.get("environment", String.class), "environment"),
                required(row.get("action", String.class), "action"),
                required(row.get("outcome", String.class), "outcome"),
                required(row.get("severity", String.class), "severity"),
                required(row.get("summary_code", String.class), "summary_code"),
                row.get("reason_code", String.class), row.get("diagnostic_ref", String.class),
                required(row.get("actor_type", String.class), "actor_type"),
                required(row.get("actor_id", String.class), "actor_id"),
                row.get("actor_display_snapshot", String.class),
                row.get("initiator_type", String.class), row.get("initiator_id", String.class),
                row.get("initiator_display_snapshot", String.class),
                row.get("parent_actor_type", String.class), row.get("parent_actor_id", String.class),
                row.get("parent_actor_display_snapshot", String.class),
                row.get("target_type", String.class), row.get("target_id", String.class),
                row.get("target_display_snapshot", String.class),
                row.get("tenant_id", UUID.class), row.get("project_id", UUID.class),
                required(row.get("resource_scope_type", String.class), "resource_scope_type"),
                row.get("resource_scope_id", String.class),
                row.get("request_id", String.class), row.get("correlation_id", String.class),
                row.get("causation_event_id", UUID.class), row.get("trace_id", String.class),
                row.get("session_id", UUID.class), row.get("task_id", UUID.class),
                row.get("run_id", UUID.class), row.get("execution_id", UUID.class),
                row.get("workspace_id", UUID.class), row.get("tool_call_id", UUID.class),
                row.get("parent_run_id", UUID.class),
                required(row.get("source_system", String.class), "source_system"),
                required(row.get("source_record_type", String.class), "source_record_type"),
                required(row.get("source_record_id", String.class), "source_record_id"),
                sequence.longValue(), required(row.get("provenance", String.class), "provenance"),
                required(row.get("data_classification", String.class), "data_classification"),
                required(row.get("redaction_status", String.class), "redaction_status"),
                required(row.get("retention_class", String.class), "retention_class"),
                json(row.get("changes_json", String.class), true),
                json(row.get("metadata_json", String.class), false)
        );
    }

    private JsonNode json(String value, boolean array) {
        if (value == null) {
            return array ? JsonNodeFactory.instance.arrayNode() : JsonNodeFactory.instance.objectNode();
        }
        try {
            return objectMapper.readTree(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Persisted Audit JSON is invalid", exception);
        }
    }

    private void requireScope(AuditAuthorizedScope scope) {
        if (scope == null || scope.mode() != AuditAuthorizedScope.Mode.INSTANCE_ADMIN) {
            throw new IllegalArgumentException("Server-authorized Audit scope is required");
        }
    }

    private FilterSql filters(AuditQueryFilter filter) {
        StringBuilder where = new StringBuilder("occurred_at >= :from AND occurred_at < :to ");
        List<Binding> bindings = new ArrayList<>();
        bindings.add(new Binding("from", timestamp(filter.from())));
        bindings.add(new Binding("to", timestamp(filter.to())));
        array(where, bindings, "category", "categories", filter.categories());
        array(where, bindings, "event_type", "eventTypes", filter.eventTypes());
        array(where, bindings, "outcome", "outcomes", filter.outcomes());
        array(where, bindings, "severity", "severities", filter.severities());
        exact(where, bindings, "actor_type", "actorType", filter.actorType());
        exact(where, bindings, "actor_id", "actorId", filter.actorId());
        exact(where, bindings, "initiator_type", "initiatorType", filter.initiatorType());
        exact(where, bindings, "initiator_id", "initiatorId", filter.initiatorId());
        exact(where, bindings, "target_type", "targetType", filter.targetType());
        exact(where, bindings, "target_id", "targetId", filter.targetId());
        exact(where, bindings, "project_id", "projectId", filter.projectId());
        exact(where, bindings, "source_system", "sourceSystem", filter.sourceSystem());
        exact(where, bindings, "request_id", "requestId", filter.requestId());
        exact(where, bindings, "correlation_id", "correlationId", filter.correlationId());
        exact(where, bindings, "trace_id", "traceId", filter.traceId());
        exact(where, bindings, "session_id", "sessionId", filter.sessionId());
        exact(where, bindings, "task_id", "taskId", filter.taskId());
        exact(where, bindings, "run_id", "runId", filter.runId());
        exact(where, bindings, "execution_id", "executionId", filter.executionId());
        return new FilterSql(where.toString(), List.copyOf(bindings));
    }

    private static DatabaseClient.GenericExecuteSpec bind(
            DatabaseClient.GenericExecuteSpec spec,
            List<Binding> bindings
    ) {
        DatabaseClient.GenericExecuteSpec bound = spec;
        for (Binding binding : bindings) {
            bound = bound.bind(binding.name(), binding.value());
        }
        return bound;
    }

    private static long number(Row row, String column) {
        return required(row.get(column, Number.class), column).longValue();
    }

    private static void exact(
            StringBuilder sql,
            List<Binding> bindings,
            String column,
            String parameter,
            Object value
    ) {
        if (value != null) {
            sql.append("AND ").append(column).append(" = :").append(parameter).append(' ');
            bindings.add(new Binding(parameter, value));
        }
    }

    private static void array(
            StringBuilder sql,
            List<Binding> bindings,
            String column,
            String parameter,
            List<String> values
    ) {
        if (values != null && !values.isEmpty()) {
            sql.append("AND ").append(column).append(" = ANY(:").append(parameter).append(") ");
            bindings.add(new Binding(parameter, values.toArray(String[]::new)));
        }
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static <T> T required(T value, String column) {
        return Objects.requireNonNull(value, "Missing Audit column " + column);
    }

    private record Binding(String name, Object value) {
    }

    private record FilterSql(String where, List<Binding> bindings) {
    }
}
