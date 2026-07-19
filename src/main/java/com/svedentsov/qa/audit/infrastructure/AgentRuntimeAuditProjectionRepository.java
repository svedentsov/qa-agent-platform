package com.svedentsov.qa.audit.infrastructure;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;

/** Finds only native runtime facts whose deterministic canonical projection is incomplete. */
@Repository
public class AgentRuntimeAuditProjectionRepository {

    private final DatabaseClient databaseClient;

    public AgentRuntimeAuditProjectionRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Flux<AgentRuntimeAuditProjectionRow> findUnprojected(int limit) {
        if (limit < 1 || limit > 500) {
            return Flux.error(new IllegalArgumentException("Agent Audit projection limit must be between 1 and 500"));
        }
        return databaseClient.sql("""
                SELECT native_event.event_id,
                       native_event.run_id,
                       native_event.session_id,
                       native_event.branch_id,
                       native_event.turn_id,
                       native_event.task_id,
                       native_event.sequence AS native_sequence,
                       native_event.event_type,
                       native_event.tool_call_id,
                       native_event.decision_type,
                       decision.decision_type AS decision_type_for_observation,
                       COALESCE(
                           native_event.payload #>> '{decision,target}',
                           decision.payload #>> '{decision,target}'
                       ) AS decision_target,
                       decision.action_safety AS decision_action_safety,
                       native_event.outcome_status,
                       COALESCE(native_event.failure_code, delegation.failure_code) AS failure_code,
                       native_run.capability_profile,
                       task.actor_user_id,
                       task.resource_scope_type,
                       task.resource_scope_id,
                       CASE
                           WHEN native_run.seed_payload #>> '{correlation,executionId}'
                                ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
                           THEN (native_run.seed_payload #>> '{correlation,executionId}')::uuid
                           ELSE NULL
                       END AS native_execution_id,
                       delegation.parent_run_id,
                       delegation.parent_execution_id,
                       delegation.child_run_id,
                       delegation.child_execution_id,
                       delegation.status AS delegation_status,
                       CASE
                           WHEN native_event.event_type = 'OBSERVATION_COMMITTED'
                                AND delegation.completed_at IS NOT NULL
                           THEN delegation.completed_at
                           ELSE native_event.created_at
                       END AS created_at
                  FROM agent_runtime_native_events native_event
                  JOIN agent_runtime_native_runs native_run
                    ON native_run.run_id = native_event.run_id
                  JOIN async_tasks task
                    ON task.id = native_event.task_id
                  LEFT JOIN agent_runtime_native_events decision
                    ON decision.run_id = native_event.run_id
                   AND decision.tool_call_id = native_event.tool_call_id
                   AND decision.event_type = 'DECISION_PENDING'
                  LEFT JOIN agent_runtime_native_events observation
                    ON observation.run_id = native_event.run_id
                   AND observation.tool_call_id = native_event.tool_call_id
                   AND observation.event_type = 'OBSERVATION_COMMITTED'
                  LEFT JOIN LATERAL (
                       SELECT durable.handle_id,
                              durable.parent_run_id,
                              durable.parent_execution_id,
                              durable.child_run_id,
                              durable.child_execution_id,
                              durable.status,
                              durable.failure_code,
                              durable.completed_at
                         FROM agent_async_delegations durable
                        WHERE durable.parent_run_id = native_event.run_id
                          AND durable.task_id = native_event.task_id
                          AND durable.child_run_id IS NOT NULL
                          AND durable.child_run_id <> durable.parent_run_id
                          AND durable.child_execution_id <> durable.parent_execution_id
                          AND durable.child_run_id <> durable.child_execution_id
                          AND durable.parent_execution_id::text = COALESCE(
                              native_event.payload #>> '{observation,details,parentExecutionId}',
                              observation.payload #>> '{observation,details,parentExecutionId}'
                          )
                          AND durable.child_execution_id::text = COALESCE(
                              native_event.payload #>> '{observation,details,childExecutionId}',
                              observation.payload #>> '{observation,details,childExecutionId}'
                          )
                          AND NOT EXISTS (
                              SELECT 1
                                FROM agent_async_delegations conflicting
                               WHERE conflicting.handle_id <> durable.handle_id
                                 AND conflicting.parent_run_id = durable.parent_run_id
                                 AND conflicting.parent_execution_id = durable.parent_execution_id
                                 AND conflicting.child_execution_id = durable.child_execution_id
                                 AND conflicting.child_run_id IS DISTINCT FROM durable.child_run_id
                          )
                        ORDER BY durable.created_at, durable.handle_id
                        LIMIT 1
                  ) delegation ON TRUE
                 WHERE (
                       native_event.event_type = 'RUN_STARTED'
                       AND (
                           NOT EXISTS (
                               SELECT 1 FROM audit_events projected
                                WHERE projected.source_system = 'agent-runtime'
                                  AND projected.source_record_type = 'agent_runtime_native_events'
                                  AND projected.source_record_id = native_event.event_id::text
                                  AND projected.source_sequence = 0
                           )
                           OR NOT EXISTS (
                               SELECT 1 FROM audit_events projected
                                WHERE projected.source_system = 'agent-runtime'
                                  AND projected.source_record_type = 'agent_runtime_native_events'
                                  AND projected.source_record_id = native_event.event_id::text
                                  AND projected.source_sequence = 1
                           )
                       )
                   ) OR (
                       native_event.event_type = 'RUN_TERMINAL'
                       AND (
                           NOT EXISTS (
                               SELECT 1 FROM audit_events projected
                                WHERE projected.source_system = 'agent-runtime'
                                  AND projected.source_record_type = 'agent_runtime_native_events'
                                  AND projected.source_record_id = native_event.event_id::text
                                  AND projected.source_sequence = 0
                           )
                           OR (
                               native_event.tool_call_id IS NOT NULL
                               AND native_event.outcome_status IN ('COMPLETED', 'FAILED', 'CONTROLLED_STOP')
                               AND NOT EXISTS (
                                   SELECT 1 FROM audit_events projected
                                    WHERE projected.source_system = 'agent-runtime'
                                      AND projected.source_record_type = 'agent_runtime_native_events'
                                      AND projected.source_record_id = native_event.event_id::text
                                      AND projected.source_sequence = 1
                               )
                           )
                           OR (
                               native_event.tool_call_id IS NOT NULL
                               AND native_event.outcome_status IN ('COMPLETED', 'FAILED')
                               AND NOT EXISTS (
                                   SELECT 1 FROM audit_events projected
                                    WHERE projected.source_system = 'agent-runtime'
                                      AND projected.source_record_type = 'agent_runtime_native_events'
                                      AND projected.source_record_id = native_event.event_id::text
                                      AND projected.source_sequence = 2
                               )
                           )
                       )
                   ) OR (
                       native_event.event_type = 'DECISION_PENDING'
                       AND native_event.decision_type IN ('CALL_AGENT', 'DELEGATE_TASK')
                       AND delegation.handle_id IS NOT NULL
                       AND NOT EXISTS (
                           SELECT 1 FROM audit_events projected
                            WHERE projected.source_system = 'agent-runtime'
                              AND projected.source_record_type = 'agent_runtime_native_events'
                              AND projected.source_record_id = native_event.event_id::text
                              AND projected.source_sequence = 0
                       )
                   ) OR (
                       native_event.event_type = 'OBSERVATION_COMMITTED'
                       AND (
                           (
                               native_event.outcome_status = 'PENDING_APPROVAL'
                               AND NOT EXISTS (
                                   SELECT 1 FROM audit_events projected
                                    WHERE projected.source_system = 'agent-runtime'
                                      AND projected.source_record_type = 'agent_runtime_native_events'
                                      AND projected.source_record_id = native_event.event_id::text
                                      AND projected.source_sequence = 0
                               )
                           )
                           OR (
                               decision.decision_type IN ('CALL_AGENT', 'DELEGATE_TASK')
                               AND native_event.outcome_status <> 'PENDING_APPROVAL'
                               AND delegation.status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED')
                               AND NOT EXISTS (
                                   SELECT 1 FROM audit_events projected
                                    WHERE projected.source_system = 'agent-runtime'
                                      AND projected.source_record_type = 'agent_runtime_native_events'
                                      AND projected.source_record_id = native_event.event_id::text
                                      AND projected.source_sequence = 1
                               )
                           )
                           OR (
                               decision.action_safety = 'SIDE_EFFECT'
                               AND native_event.outcome_status <> 'PENDING_APPROVAL'
                               AND (
                                   decision.decision_type NOT IN ('CALL_AGENT', 'DELEGATE_TASK')
                                   OR delegation.status IN (
                                       'SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED'
                                   )
                               )
                               AND NOT EXISTS (
                                   SELECT 1 FROM audit_events projected
                                    WHERE projected.source_system = 'agent-runtime'
                                      AND projected.source_record_type = 'agent_runtime_native_events'
                                      AND projected.source_record_id = native_event.event_id::text
                                      AND projected.source_sequence = 2
                               )
                           )
                       )
                   )
                 ORDER BY native_event.created_at, native_event.event_id
                 LIMIT :limit
                """)
                .bind("limit", limit)
                .map((row, metadata) -> new AgentRuntimeAuditProjectionRow(
                        row.get("event_id", java.util.UUID.class),
                        row.get("run_id", java.util.UUID.class),
                        row.get("session_id", java.util.UUID.class),
                        row.get("branch_id", java.util.UUID.class),
                        row.get("turn_id", java.util.UUID.class),
                        row.get("task_id", java.util.UUID.class),
                        number(row.get("native_sequence", Number.class)),
                        row.get("event_type", String.class),
                        row.get("tool_call_id", java.util.UUID.class),
                        firstNonBlank(
                                row.get("decision_type", String.class),
                                row.get("decision_type_for_observation", String.class)
                        ),
                        row.get("decision_target", String.class),
                        row.get("decision_action_safety", String.class),
                        row.get("outcome_status", String.class),
                        row.get("failure_code", String.class),
                        row.get("capability_profile", String.class),
                        row.get("actor_user_id", java.util.UUID.class),
                        row.get("resource_scope_type", String.class),
                        row.get("resource_scope_id", String.class),
                        row.get("native_execution_id", java.util.UUID.class),
                        row.get("parent_run_id", java.util.UUID.class),
                        row.get("parent_execution_id", java.util.UUID.class),
                        row.get("child_run_id", java.util.UUID.class),
                        row.get("child_execution_id", java.util.UUID.class),
                        row.get("delegation_status", String.class),
                        row.get("created_at", OffsetDateTime.class).toInstant()
                ))
                .all();
    }

    private static long number(Number value) {
        return value == null ? 0L : value.longValue();
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }
}
