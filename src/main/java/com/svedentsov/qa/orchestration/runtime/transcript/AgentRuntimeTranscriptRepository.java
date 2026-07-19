package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
class AgentRuntimeTranscriptRepository {

    private static final String RUN_COLUMNS = """
        run_id, session_id, branch_id, turn_id, task_id, status,
        capability_profile, toolset_fingerprint,
        seed_payload::text AS seed_payload_json, seed_payload_hash,
        next_sequence, iteration, agent_call_count, final_answer, failure_code,
        lease_owner, lease_token, lease_expires_at,
        created_at, updated_at, terminal_at, optimistic_version
        """;

    private static final String EVENT_COLUMNS = """
        event_id, run_id, session_id, branch_id, turn_id, task_id,
        sequence, event_type, tool_call_id, decision_type, action_safety,
        idempotency_key, outcome_status, failure_code,
        payload::text AS payload_json, payload_hash,
        provider_usage::text AS provider_usage_json,
        evidence_ids, created_at
        """;

    private final DatabaseClient databaseClient;
    private final OrchestrationIdSource idSource;

    AgentRuntimeTranscriptRepository(
            DatabaseClient databaseClient,
            OrchestrationIdSource idSource
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    Mono<AgentRuntimeNativeRunRecord> insertRun(
        AgentRuntimeCorrelationIds correlation,
        String capabilityProfile,
        String toolsetFingerprint,
        String seedPayloadJson
    ) {
        AgentRuntimeCorrelationIds ids = requireRunCorrelation(correlation);
        return databaseClient.sql("""
                INSERT INTO agent_runtime_native_runs (
                    run_id, session_id, branch_id, turn_id, task_id,
                    capability_profile, toolset_fingerprint, seed_payload
                ) VALUES (
                    :runId, :sessionId, :branchId, :turnId, :taskId,
                    :capabilityProfile, :toolsetFingerprint, CAST(:seedPayload AS jsonb)
                )
                ON CONFLICT (run_id) DO NOTHING
                RETURNING %s
                """.formatted(RUN_COLUMNS))
            .bind("runId", ids.runId())
            .bind("sessionId", ids.sessionId())
            .bind("branchId", ids.branchId())
            .bind("turnId", ids.turnId())
            .bind("taskId", ids.taskId())
            .bind("capabilityProfile", capabilityProfile)
            .bind("toolsetFingerprint", toolsetFingerprint)
            .bind("seedPayload", seedPayloadJson)
            .map((row, metadata) -> mapRun(row))
            .one();
    }

    Mono<AgentRuntimeNativeRunRecord> findRun(UUID runId) {
        return databaseClient.sql("""
                SELECT %s
                FROM agent_runtime_native_runs
                WHERE run_id = :runId
                """.formatted(RUN_COLUMNS))
            .bind("runId", Objects.requireNonNull(runId, "runId"))
            .map((row, metadata) -> mapRun(row))
            .one();
    }

    Flux<AgentRuntimeNativeRunRecord> findRunsByTask(UUID taskId) {
        return databaseClient.sql("""
                SELECT %s
                FROM agent_runtime_native_runs
                WHERE task_id = :taskId
                ORDER BY created_at, run_id
                """.formatted(RUN_COLUMNS))
            .bind("taskId", Objects.requireNonNull(taskId, "taskId"))
            .map((row, metadata) -> mapRun(row))
            .all();
    }

    Flux<AgentRuntimeNativeEventRecord> findEvents(UUID runId) {
        return databaseClient.sql("""
                SELECT %s
                FROM agent_runtime_native_events
                WHERE run_id = :runId
                ORDER BY sequence, event_id
                """.formatted(EVENT_COLUMNS))
            .bind("runId", Objects.requireNonNull(runId, "runId"))
            .map((row, metadata) -> mapEvent(row))
            .all();
    }

    Mono<AgentRuntimeNativeEventRecord> findToolEvent(
        UUID runId,
        UUID toolCallId,
        AgentRuntimeNativeEventType eventType
    ) {
        return databaseClient.sql("""
                SELECT %s
                FROM agent_runtime_native_events
                WHERE run_id = :runId
                  AND tool_call_id = :toolCallId
                  AND event_type = :eventType
                """.formatted(EVENT_COLUMNS))
            .bind("runId", runId)
            .bind("toolCallId", toolCallId)
            .bind("eventType", eventType.name())
            .map((row, metadata) -> mapEvent(row))
            .one();
    }

    Mono<AgentRuntimeNativeEventRecord> appendRunStarted(
        AgentRuntimeCorrelationIds correlation,
        String payloadJson
    ) {
        return appendUnpairedEvent(
            correlation,
            AgentRuntimeNativeEventType.RUN_STARTED,
            null,
            null,
            null,
            null,
            payloadJson,
            "{}",
            List.of(),
            "RUNNING"
        );
    }

    Mono<AgentRuntimeNativeEventRecord> appendDecision(
        AgentRuntimeCorrelationIds correlation,
        String decisionType,
        AgentRuntimeActionSafety actionSafety,
        String idempotencyKey,
        String payloadJson,
        String providerUsageJson
    ) {
        AgentRuntimeCorrelationIds ids = requireToolCorrelation(correlation);
        return databaseClient.sql("""
                WITH advanced AS (
                    UPDATE agent_runtime_native_runs native_run
                       SET next_sequence = native_run.next_sequence + 1
                     WHERE native_run.run_id = :runId
                       AND native_run.status = 'RUNNING'
                       AND NOT EXISTS (
                           SELECT 1
                             FROM agent_runtime_native_events existing
                            WHERE existing.run_id = native_run.run_id
                              AND existing.tool_call_id = :toolCallId
                              AND existing.event_type = 'DECISION_PENDING'
                       )
                    RETURNING native_run.*
                )
                INSERT INTO agent_runtime_native_events (
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, tool_call_id, decision_type,
                    action_safety, idempotency_key, payload, provider_usage
                )
                SELECT :eventId, advanced.run_id, advanced.session_id, advanced.branch_id,
                       advanced.turn_id, advanced.task_id, advanced.next_sequence,
                       'DECISION_PENDING', :toolCallId, :decisionType,
                       :actionSafety, :idempotencyKey,
                       CAST(:payload AS jsonb), CAST(:providerUsage AS jsonb)
                  FROM advanced
                RETURNING %s
                """.formatted(EVENT_COLUMNS))
            .bind("runId", ids.runId())
            .bind("toolCallId", ids.toolCallId())
            .bind("eventId", nextEventId())
            .bind("decisionType", decisionType)
            .bind("actionSafety", actionSafety.name())
            .bind("idempotencyKey", idempotencyKey)
            .bind("payload", payloadJson)
            .bind("providerUsage", providerUsageJson)
            .map((row, metadata) -> mapEvent(row))
            .one();
    }

    Mono<AgentRuntimeNativeEventRecord> appendObservation(
        AgentRuntimeCorrelationIds correlation,
        int expectedIteration,
        int nextAgentCallCount,
        String outcomeStatus,
        String failureCode,
        String payloadJson,
        String providerUsageJson,
        List<UUID> evidenceIds,
        boolean pendingApproval
    ) {
        AgentRuntimeCorrelationIds ids = requireToolCorrelation(correlation);
        String nextStatus = pendingApproval ? "PENDING_APPROVAL" : "RUNNING";
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                WITH advanced AS (
                    UPDATE agent_runtime_native_runs native_run
                       SET next_sequence = native_run.next_sequence + 1,
                           iteration = native_run.iteration + 1,
                           agent_call_count = :nextAgentCallCount,
                           status = :nextStatus
                     WHERE native_run.run_id = :runId
                       AND native_run.status = 'RUNNING'
                       AND native_run.iteration = :expectedIteration
                       AND :nextAgentCallCount >= native_run.agent_call_count
                       AND :nextAgentCallCount <= native_run.iteration + 1
                       AND EXISTS (
                           SELECT 1
                             FROM agent_runtime_native_events pending
                            WHERE pending.run_id = native_run.run_id
                              AND pending.tool_call_id = :toolCallId
                              AND pending.event_type = 'DECISION_PENDING'
                       )
                       AND NOT EXISTS (
                           SELECT 1
                             FROM agent_runtime_native_events existing
                            WHERE existing.run_id = native_run.run_id
                              AND existing.tool_call_id = :toolCallId
                              AND existing.event_type = 'OBSERVATION_COMMITTED'
                       )
                    RETURNING native_run.*
                )
                INSERT INTO agent_runtime_native_events (
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, tool_call_id, outcome_status,
                    failure_code, payload, provider_usage, evidence_ids
                )
                SELECT :eventId, advanced.run_id, advanced.session_id, advanced.branch_id,
                       advanced.turn_id, advanced.task_id, advanced.next_sequence,
                       'OBSERVATION_COMMITTED', :toolCallId, :outcomeStatus,
                       :failureCode, CAST(:payload AS jsonb), CAST(:providerUsage AS jsonb),
                       CAST(:evidenceIds AS uuid[])
                  FROM advanced
                RETURNING %s
                """.formatted(EVENT_COLUMNS))
            .bind("runId", ids.runId())
            .bind("toolCallId", ids.toolCallId())
            .bind("expectedIteration", expectedIteration)
            .bind("nextAgentCallCount", nextAgentCallCount)
            .bind("nextStatus", nextStatus)
            .bind("eventId", nextEventId())
            .bind("outcomeStatus", outcomeStatus)
            .bind("payload", payloadJson)
            .bind("providerUsage", providerUsageJson)
            .bind("evidenceIds", uuidArrayLiteral(evidenceIds));
        spec = bindNullable(spec, "failureCode", failureCode, String.class);
        return spec.map((row, metadata) -> mapEvent(row)).one();
    }

    Mono<AgentRuntimeNativeEventRecord> appendPlannerRepair(
        AgentRuntimeCorrelationIds correlation,
        int expectedIteration,
        String eventType,
        String failureCode,
        String payloadJson,
        String providerUsageJson
    ) {
        AgentRuntimeCorrelationIds ids = requireRunCorrelation(correlation);
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                WITH advanced AS (
                    UPDATE agent_runtime_native_runs native_run
                       SET next_sequence = native_run.next_sequence + 1,
                           iteration = native_run.iteration + 1
                     WHERE native_run.run_id = :runId
                       AND native_run.status = 'RUNNING'
                       AND native_run.iteration = :expectedIteration
                    RETURNING native_run.*
                )
                INSERT INTO agent_runtime_native_events (
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, action_safety, outcome_status,
                    failure_code, payload, provider_usage
                )
                SELECT :eventId, advanced.run_id, advanced.session_id, advanced.branch_id,
                       advanced.turn_id, advanced.task_id, advanced.next_sequence,
                       :eventType, 'PLANNER_REPAIR', 'FAILURE', :failureCode,
                       CAST(:payload AS jsonb), CAST(:providerUsage AS jsonb)
                  FROM advanced
                RETURNING %s
                """.formatted(EVENT_COLUMNS))
            .bind("runId", ids.runId())
            .bind("expectedIteration", expectedIteration)
            .bind("eventId", nextEventId())
            .bind("eventType", eventType)
            .bind("payload", payloadJson)
            .bind("providerUsage", providerUsageJson);
        spec = bindNullable(spec, "failureCode", failureCode, String.class);
        return spec.map((row, metadata) -> mapEvent(row)).one();
    }

    Mono<AgentRuntimeNativeEventRecord> completeRun(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeNativeRunStatus status,
        String finalAnswer,
        String failureCode,
        String payloadJson
    ) {
        return completeRun(correlation, status, finalAnswer, failureCode, payloadJson, null, false);
    }

    Mono<AgentRuntimeNativeEventRecord> completeRunFenced(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeNativeRunStatus status,
        String finalAnswer,
        String failureCode,
        String payloadJson,
        UUID recoveryLeaseToken
    ) {
        return completeRun(
            correlation, status, finalAnswer, failureCode, payloadJson, recoveryLeaseToken, true
        );
    }

    private Mono<AgentRuntimeNativeEventRecord> completeRun(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeNativeRunStatus status,
        String finalAnswer,
        String failureCode,
        String payloadJson,
        UUID recoveryLeaseToken,
        boolean fenced
    ) {
        AgentRuntimeCorrelationIds ids = requireRunCorrelation(correlation);
        String leaseFence = !fenced
            ? ""
            : recoveryLeaseToken == null
                ? "AND native_run.lease_token IS NULL"
                : "AND native_run.lease_token = :recoveryLeaseToken "
                    + "AND native_run.lease_expires_at >= now()";
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                WITH advanced AS (
                    UPDATE agent_runtime_native_runs native_run
                       SET next_sequence = native_run.next_sequence + 1,
                           status = :status,
                           final_answer = :finalAnswer,
                           failure_code = :failureCode,
                           terminal_at = now(),
                           lease_owner = NULL,
                           lease_token = NULL,
                           lease_expires_at = NULL
                     WHERE native_run.run_id = :runId
                       AND native_run.session_id = :sessionId
                       AND native_run.branch_id = :branchId
                        AND native_run.turn_id = :turnId
                        AND native_run.task_id = :taskId
                        AND native_run.status IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL')
                       %s
                     RETURNING native_run.*
                )
                INSERT INTO agent_runtime_native_events (
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, action_safety, outcome_status,
                    failure_code, payload
                )
                SELECT :eventId, advanced.run_id, advanced.session_id, advanced.branch_id,
                       advanced.turn_id, advanced.task_id, advanced.next_sequence,
                       'RUN_TERMINAL', 'TERMINAL', :status, :failureCode,
                       CAST(:payload AS jsonb)
                  FROM advanced
                RETURNING %s
                """.formatted(leaseFence, EVENT_COLUMNS))
            .bind("runId", ids.runId())
            .bind("sessionId", ids.sessionId())
            .bind("branchId", ids.branchId())
            .bind("turnId", ids.turnId())
            .bind("taskId", ids.taskId())
            .bind("status", status.name())
            .bind("eventId", nextEventId())
            .bind("payload", payloadJson);
        if (fenced && recoveryLeaseToken != null) {
            spec = spec.bind("recoveryLeaseToken", recoveryLeaseToken);
        }
        spec = bindNullable(spec, "finalAnswer", finalAnswer, String.class);
        spec = bindNullable(spec, "failureCode", failureCode, String.class);
        return spec.map((row, metadata) -> mapEvent(row)).one();
    }

    /**
     * Closes only the run/tool checkpoint that actually emitted PENDING_APPROVAL.
     * All accepted-turn coordinates participate in the compare-and-set predicate;
     * run_id alone is intentionally insufficient at this trust boundary.
     */
    Mono<AgentRuntimeNativeEventRecord> completePendingApprovalRun(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeNativeRunStatus status,
        String finalAnswer,
        String failureCode,
        String payloadJson
    ) {
        AgentRuntimeCorrelationIds ids = requireToolCorrelation(correlation);
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                WITH advanced AS (
                    UPDATE agent_runtime_native_runs native_run
                       SET next_sequence = native_run.next_sequence + 1,
                           status = :status,
                           final_answer = :finalAnswer,
                           failure_code = :failureCode,
                           terminal_at = now(),
                           lease_owner = NULL,
                           lease_token = NULL,
                           lease_expires_at = NULL
                     WHERE native_run.run_id = :runId
                       AND native_run.session_id = :sessionId
                       AND native_run.branch_id = :branchId
                       AND native_run.turn_id = :turnId
                       AND native_run.task_id = :taskId
                       AND native_run.status = 'PENDING_APPROVAL'
                       AND EXISTS (
                           SELECT 1
                           FROM agent_runtime_native_events approval_event
                           WHERE approval_event.run_id = native_run.run_id
                             AND approval_event.session_id = native_run.session_id
                             AND approval_event.branch_id = native_run.branch_id
                             AND approval_event.turn_id = native_run.turn_id
                             AND approval_event.task_id = native_run.task_id
                             AND approval_event.tool_call_id = :toolCallId
                             AND approval_event.event_type = 'OBSERVATION_COMMITTED'
                             AND approval_event.outcome_status = 'PENDING_APPROVAL'
                       )
                    RETURNING native_run.*
                )
                INSERT INTO agent_runtime_native_events (
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, tool_call_id, action_safety, outcome_status,
                    failure_code, payload
                )
                SELECT :eventId, advanced.run_id, advanced.session_id, advanced.branch_id,
                       advanced.turn_id, advanced.task_id, advanced.next_sequence,
                       'RUN_TERMINAL', :toolCallId, 'TERMINAL', :status, :failureCode,
                       CAST(:payload AS jsonb)
                  FROM advanced
                RETURNING %s
                """.formatted(EVENT_COLUMNS))
            .bind("runId", ids.runId())
            .bind("sessionId", ids.sessionId())
            .bind("branchId", ids.branchId())
            .bind("turnId", ids.turnId())
            .bind("taskId", ids.taskId())
            .bind("toolCallId", ids.toolCallId())
            .bind("status", Objects.requireNonNull(status, "status").name())
            .bind("eventId", nextEventId())
            .bind("payload", Objects.requireNonNull(payloadJson, "payloadJson"));
        spec = bindNullable(spec, "finalAnswer", finalAnswer, String.class);
        spec = bindNullable(spec, "failureCode", failureCode, String.class);
        return spec.map((row, metadata) -> mapEvent(row)).one();
    }

    Flux<AgentRuntimeNativeEventRecord> completeRunsForTask(
        UUID taskId,
        AgentRuntimeNativeRunStatus status,
        String finalAnswer,
        String failureCode,
        String payloadJson
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                WITH advanced AS (
                    UPDATE agent_runtime_native_runs native_run
                       SET next_sequence = native_run.next_sequence + 1,
                           status = :status,
                           final_answer = :finalAnswer,
                           failure_code = :failureCode,
                           terminal_at = now(),
                           lease_owner = NULL,
                           lease_token = NULL,
                           lease_expires_at = NULL
                     WHERE native_run.task_id = :taskId
                       AND native_run.status IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL')
                    RETURNING native_run.*
                )
                INSERT INTO agent_runtime_native_events (
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, action_safety, outcome_status,
                    failure_code, payload
                )
                SELECT gen_random_uuid(), advanced.run_id, advanced.session_id, advanced.branch_id,
                       advanced.turn_id, advanced.task_id, advanced.next_sequence,
                       'RUN_TERMINAL', 'TERMINAL', :status, :failureCode,
                       CAST(:payload AS jsonb)
                  FROM advanced
                RETURNING %s
                """.formatted(EVENT_COLUMNS))
            .bind("taskId", Objects.requireNonNull(taskId, "taskId"))
            .bind("status", Objects.requireNonNull(status, "status").name())
            .bind("payload", Objects.requireNonNull(payloadJson, "payloadJson"));
        spec = bindNullable(spec, "finalAnswer", finalAnswer, String.class);
        spec = bindNullable(spec, "failureCode", failureCode, String.class);
        return spec.map((row, metadata) -> mapEvent(row)).all();
    }

    Flux<AgentRuntimeNativeRunRecord> findRecoverable(int limit, Instant staleBefore) {
        return databaseClient.sql("""
                SELECT %s
                FROM agent_runtime_native_runs native_run
                WHERE native_run.status IN ('RUNNING', 'RESUME_PENDING')
                  AND (native_run.lease_expires_at IS NULL OR native_run.lease_expires_at < now())
                  AND native_run.updated_at <= :staleBefore
                  AND EXISTS (
                      SELECT 1
                      FROM async_tasks task
                      WHERE task.id = native_run.task_id
                        AND task.status IN ('RUNNING', 'PENDING_APPROVAL')
                  )
                ORDER BY native_run.updated_at, native_run.run_id
                LIMIT :limit
                """.formatted(RUN_COLUMNS))
            .bind("limit", Math.max(1, limit))
            .bind("staleBefore", Objects.requireNonNull(staleBefore, "staleBefore").atOffset(ZoneOffset.UTC))
            .map((row, metadata) -> mapRun(row))
            .all();
    }

    Mono<AgentRuntimeNativeRunRecord> claimRecovery(
        UUID runId,
        String leaseOwner,
        UUID leaseToken,
        Instant staleBefore,
        Instant leaseExpiresAt
    ) {
        return databaseClient.sql("""
                UPDATE agent_runtime_native_runs native_run
                   SET status = 'RESUME_PENDING',
                       lease_owner = :leaseOwner,
                       lease_token = :leaseToken,
                       lease_expires_at = :leaseExpiresAt
                 WHERE native_run.run_id = :runId
                   AND native_run.status IN ('RUNNING', 'RESUME_PENDING')
                   AND (native_run.lease_expires_at IS NULL OR native_run.lease_expires_at < now())
                   AND native_run.updated_at <= :staleBefore
                   AND EXISTS (
                       SELECT 1
                       FROM async_tasks task
                       WHERE task.id = native_run.task_id
                          AND task.status IN ('RUNNING', 'PENDING_APPROVAL')
                   )
                RETURNING %s
                """.formatted(RUN_COLUMNS))
            .bind("runId", runId)
            .bind("leaseOwner", leaseOwner)
            .bind("leaseToken", leaseToken)
            .bind("staleBefore", Objects.requireNonNull(staleBefore, "staleBefore").atOffset(ZoneOffset.UTC))
            .bind("leaseExpiresAt", leaseExpiresAt.atOffset(ZoneOffset.UTC))
            .map((row, metadata) -> mapRun(row))
            .one();
    }

    Mono<AgentRuntimeNativeRunRecord> resumeClaimedRun(UUID runId, UUID leaseToken) {
        return databaseClient.sql("""
                UPDATE agent_runtime_native_runs native_run
                   SET status = 'RUNNING'
                      WHERE native_run.run_id = :runId
                        AND native_run.status = 'RESUME_PENDING'
                        AND native_run.lease_token = :leaseToken
                        AND native_run.lease_expires_at >= now()
                   AND native_run.lease_expires_at >= now()
                   AND EXISTS (
                       SELECT 1
                       FROM async_tasks task
                       WHERE task.id = native_run.task_id
                         AND task.status IN ('RUNNING', 'PENDING_APPROVAL')
                   )
                RETURNING %s
                """.formatted(RUN_COLUMNS))
            .bind("runId", runId)
            .bind("leaseToken", leaseToken)
            .map((row, metadata) -> mapRun(row))
            .one();
    }

    Mono<Long> releaseRecoveryLease(UUID runId, UUID leaseToken) {
        return databaseClient.sql("""
                UPDATE agent_runtime_native_runs
                   SET lease_owner = NULL,
                       lease_token = NULL,
                       lease_expires_at = NULL
                 WHERE run_id = :runId
                   AND status IN ('RUNNING', 'PENDING_APPROVAL')
                   AND lease_token = :leaseToken
                """)
            .bind("runId", Objects.requireNonNull(runId, "runId"))
            .bind("leaseToken", Objects.requireNonNull(leaseToken, "leaseToken"))
            .fetch()
            .rowsUpdated()
            .map(Number::longValue);
    }

    Mono<AgentRuntimeNativeEventRecord> requireRecoveryAction(
        UUID runId,
        UUID leaseToken,
        UUID toolCallId,
        String failureCode,
        String payloadJson
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                WITH advanced AS (
                    UPDATE agent_runtime_native_runs native_run
                       SET next_sequence = native_run.next_sequence + 1,
                           status = 'RECOVERY_ACTION_REQUIRED',
                           failure_code = :failureCode,
                           terminal_at = now(),
                           lease_owner = NULL,
                           lease_token = NULL,
                           lease_expires_at = NULL
                     WHERE native_run.run_id = :runId
                       AND native_run.status = 'RESUME_PENDING'
                       AND native_run.lease_token = :leaseToken
                    RETURNING native_run.*
                )
                INSERT INTO agent_runtime_native_events (
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, tool_call_id, action_safety,
                    outcome_status, failure_code, payload
                )
                SELECT :eventId, advanced.run_id, advanced.session_id, advanced.branch_id,
                       advanced.turn_id, advanced.task_id, advanced.next_sequence,
                       'RECOVERY_ACTION_REQUIRED', :toolCallId, 'SIDE_EFFECT',
                       'RECOVERY_ACTION_REQUIRED', :failureCode, CAST(:payload AS jsonb)
                  FROM advanced
                RETURNING %s
                """.formatted(EVENT_COLUMNS))
            .bind("runId", runId)
            .bind("leaseToken", leaseToken)
            .bind("eventId", nextEventId())
            .bind("failureCode", failureCode)
            .bind("payload", payloadJson);
        spec = bindNullable(spec, "toolCallId", toolCallId, UUID.class);
        return spec.map((row, metadata) -> mapEvent(row)).one();
    }

    Mono<AgentRuntimeNativeEventRecord> markAmbiguousRecoveryAction(
        UUID runId,
        UUID toolCallId,
        String failureCode,
        String payloadJson,
        UUID recoveryLeaseToken
    ) {
        String leaseFence = recoveryLeaseToken == null
            ? "AND native_run.lease_token IS NULL"
            : "AND native_run.lease_token = :recoveryLeaseToken "
                + "AND native_run.lease_expires_at >= now()";
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                WITH advanced AS (
                    UPDATE agent_runtime_native_runs native_run
                       SET next_sequence = native_run.next_sequence + 1,
                           status = 'RECOVERY_ACTION_REQUIRED',
                           failure_code = :failureCode,
                           terminal_at = now(),
                           lease_owner = NULL,
                           lease_token = NULL,
                           lease_expires_at = NULL
                      WHERE native_run.run_id = :runId
                        AND native_run.status = 'RUNNING'
                       %s
                     RETURNING native_run.*
                )
                INSERT INTO agent_runtime_native_events (
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, tool_call_id, action_safety,
                    outcome_status, failure_code, payload
                )
                SELECT :eventId, advanced.run_id, advanced.session_id, advanced.branch_id,
                       advanced.turn_id, advanced.task_id, advanced.next_sequence,
                       'RECOVERY_ACTION_REQUIRED', :toolCallId, 'SIDE_EFFECT',
                       'RECOVERY_ACTION_REQUIRED', :failureCode, CAST(:payload AS jsonb)
                  FROM advanced
                RETURNING %s
                """.formatted(leaseFence, EVENT_COLUMNS))
            .bind("runId", runId)
            .bind("eventId", nextEventId())
            .bind("failureCode", failureCode)
            .bind("payload", payloadJson);
        if (recoveryLeaseToken != null) {
            spec = spec.bind("recoveryLeaseToken", recoveryLeaseToken);
        }
        spec = bindNullable(spec, "toolCallId", toolCallId, UUID.class);
        return spec.map((row, metadata) -> mapEvent(row)).one();
    }

    Mono<Long> deleteTerminalBefore(Instant cutoff, int limit) {
        return databaseClient.sql("""
                WITH candidates AS (
                    SELECT run_id
                    FROM agent_runtime_native_runs
                    WHERE terminal_at IS NOT NULL
                      AND terminal_at < :cutoff
                      AND status NOT IN (
                          'RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL',
                          'RECOVERY_ACTION_REQUIRED'
                      )
                    ORDER BY terminal_at, run_id
                    LIMIT :limit
                    FOR UPDATE SKIP LOCKED
                )
                DELETE FROM agent_runtime_native_runs native_run
                USING candidates
                WHERE native_run.run_id = candidates.run_id
                """)
            .bind("cutoff", cutoff.atOffset(ZoneOffset.UTC))
            .bind("limit", Math.max(1, limit))
            .fetch()
            .rowsUpdated()
            .map(Number::longValue);
    }

    Mono<Long> countByStatus(AgentRuntimeNativeRunStatus status) {
        return databaseClient.sql("""
                SELECT count(*) AS count
                FROM agent_runtime_native_runs
                WHERE status = :status
                """)
            .bind("status", status.name())
            .map((row, metadata) -> row.get("count", Long.class))
            .one()
            .defaultIfEmpty(0L);
    }

    private Mono<AgentRuntimeNativeEventRecord> appendUnpairedEvent(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeNativeEventType eventType,
        String actionSafety,
        String outcomeStatus,
        String failureCode,
        UUID toolCallId,
        String payloadJson,
        String providerUsageJson,
        List<UUID> evidenceIds,
        String requiredStatus
    ) {
        AgentRuntimeCorrelationIds ids = requireRunCorrelation(correlation);
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                WITH advanced AS (
                    UPDATE agent_runtime_native_runs native_run
                       SET next_sequence = native_run.next_sequence + 1
                     WHERE native_run.run_id = :runId
                       AND native_run.status = :requiredStatus
                       AND NOT EXISTS (
                           SELECT 1 FROM agent_runtime_native_events existing
                           WHERE existing.run_id = native_run.run_id
                             AND existing.event_type = :eventType
                       )
                    RETURNING native_run.*
                )
                INSERT INTO agent_runtime_native_events (
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, tool_call_id, action_safety,
                    outcome_status, failure_code, payload, provider_usage, evidence_ids
                )
                SELECT :eventId, advanced.run_id, advanced.session_id, advanced.branch_id,
                       advanced.turn_id, advanced.task_id, advanced.next_sequence,
                       :eventType, :toolCallId, :actionSafety, :outcomeStatus,
                       :failureCode, CAST(:payload AS jsonb), CAST(:providerUsage AS jsonb),
                       CAST(:evidenceIds AS uuid[])
                  FROM advanced
                RETURNING %s
                """.formatted(EVENT_COLUMNS))
            .bind("runId", ids.runId())
            .bind("requiredStatus", requiredStatus)
            .bind("eventId", nextEventId())
            .bind("eventType", eventType.name())
            .bind("payload", payloadJson)
            .bind("providerUsage", providerUsageJson)
            .bind("evidenceIds", uuidArrayLiteral(evidenceIds));
        spec = bindNullable(spec, "toolCallId", toolCallId, UUID.class);
        spec = bindNullable(spec, "actionSafety", actionSafety, String.class);
        spec = bindNullable(spec, "outcomeStatus", outcomeStatus, String.class);
        spec = bindNullable(spec, "failureCode", failureCode, String.class);
        return spec.map((row, metadata) -> mapEvent(row)).one();
    }

    private AgentRuntimeNativeRunRecord mapRun(Row row) {
        return new AgentRuntimeNativeRunRecord(
            row.get("run_id", UUID.class),
            row.get("session_id", UUID.class),
            row.get("branch_id", UUID.class),
            row.get("turn_id", UUID.class),
            row.get("task_id", UUID.class),
            enumValue(AgentRuntimeNativeRunStatus.class, row.get("status", String.class)),
            row.get("capability_profile", String.class),
            row.get("toolset_fingerprint", String.class),
            jsonText(row.get("seed_payload_json")),
            row.get("seed_payload_hash", String.class),
            number(row.get("next_sequence")),
            Math.toIntExact(number(row.get("iteration"))),
            Math.toIntExact(number(row.get("agent_call_count"))),
            row.get("final_answer", String.class),
            row.get("failure_code", String.class),
            row.get("lease_owner", String.class),
            row.get("lease_token", UUID.class),
            instant(row.get("lease_expires_at", OffsetDateTime.class)),
            instant(row.get("created_at", OffsetDateTime.class)),
            instant(row.get("updated_at", OffsetDateTime.class)),
            instant(row.get("terminal_at", OffsetDateTime.class)),
            number(row.get("optimistic_version"))
        );
    }

    private AgentRuntimeNativeEventRecord mapEvent(Row row) {
        return new AgentRuntimeNativeEventRecord(
            row.get("event_id", UUID.class),
            row.get("run_id", UUID.class),
            row.get("session_id", UUID.class),
            row.get("branch_id", UUID.class),
            row.get("turn_id", UUID.class),
            row.get("task_id", UUID.class),
            number(row.get("sequence")),
            enumValue(AgentRuntimeNativeEventType.class, row.get("event_type", String.class)),
            row.get("tool_call_id", UUID.class),
            row.get("decision_type", String.class),
            nullableEnum(AgentRuntimeActionSafety.class, row.get("action_safety", String.class)),
            row.get("idempotency_key", String.class),
            row.get("outcome_status", String.class),
            row.get("failure_code", String.class),
            jsonText(row.get("payload_json")),
            row.get("payload_hash", String.class),
            jsonText(row.get("provider_usage_json")),
            uuidList(row.get("evidence_ids")),
            instant(row.get("created_at", OffsetDateTime.class))
        );
    }

    private static AgentRuntimeCorrelationIds requireRunCorrelation(AgentRuntimeCorrelationIds correlation) {
        AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation");
        return ids.withoutToolCallId();
    }

    private UUID nextEventId() {
        return idSource.next("agent-runtime-native-transcript-event");
    }

    private static AgentRuntimeCorrelationIds requireToolCorrelation(AgentRuntimeCorrelationIds correlation) {
        AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation");
        if (ids.toolCallId() == null) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.CORRELATION_REQUIRED,
                "Native transcript tool event requires toolCallId."
            );
        }
        return ids;
    }

    private static String uuidArrayLiteral(List<UUID> ids) {
        List<UUID> values = List.copyOf(ids == null ? List.of() : ids);
        return "{" + values.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(",")) + "}";
    }

    private static List<UUID> uuidList(Object value) {
        if (value instanceof UUID[] array) {
            return List.copyOf(Arrays.asList(array));
        }
        if (value instanceof Object[] array) {
            return Arrays.stream(array)
                .map(item -> item instanceof UUID uuid ? uuid : UUID.fromString(String.valueOf(item)))
                .toList();
        }
        return List.of();
    }

    private static String jsonText(Object value) {
        if (value instanceof Json json) {
            return json.asString();
        }
        return value == null ? "{}" : value.toString();
    }

    private static long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Native transcript returned a non-numeric coordinate");
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static <T extends Enum<T>> T enumValue(Class<T> type, String value) {
        return Enum.valueOf(type, Objects.requireNonNull(value, type.getSimpleName()));
    }

    private static <T extends Enum<T>> T nullableEnum(Class<T> type, String value) {
        return value == null ? null : Enum.valueOf(type, value);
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
