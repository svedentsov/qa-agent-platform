package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7ReleaseContextContracts.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.JourneySource;

/** PostgreSQL-backed list and append-only J7 context capture. */
@Component
public final class PostgresJ7ReleaseContextRepository implements J7ReleaseContextRepository {

    private static final Set<String> CANDIDATE_FIELDS = Set.of(
            "schemaVersion", "releaseId", "releaseVersion", "candidateId",
            "environment", "sourceRevision", "asOf");
    private static final Set<String> QUALITY_FIELDS = Set.of("schemaVersion", "sourceRuns");
    private static final Set<String> SOURCE_RUN_FIELDS = Set.of("source", "runId");

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresJ7ReleaseContextRepository(DatabaseClient database, ObjectMapper objectMapper) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(objectMapper, "objectMapper")
                .copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
    }

    @Override
    public Flux<SourceRunOption> eligibleRuns(AssistantScope scope) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        return database.sql("""
                        WITH candidates AS (
                            SELECT run.id AS run_id, run.started_at,
                                   terminal.created_at AS completed_at,
                                   CASE run.route_journey
                                     WHEN 'J1_REQUIREMENTS_TO_TESTS' THEN 'J1_REQUIREMENTS'
                                     WHEN 'J2_IMPACT_REGRESSION' THEN 'J2_REGRESSION'
                                     WHEN 'J3_FAILURE_TRIAGE' THEN 'J3_DEFECT_RETEST'
                                     WHEN 'J4_EXPLORATORY_UI' THEN 'J4_EXPLORATORY_UI'
                                     WHEN 'J5_SECURITY_REVIEW' THEN 'J5_SECURITY'
                                     WHEN 'J6_TEST_DATA' THEN 'J6_TEST_DATA'
                                   END AS journey_source
                            FROM agent_task_workspace_runs run
                            JOIN agent_task_workspace_step_events terminal
                              ON terminal.run_id = run.id AND terminal.step_id IS NULL
                             AND terminal.run_status = 'SUCCEEDED'
                            WHERE run.execution_kind = 'ROUTE'
                              AND run.workspace_id = :workspaceId
                              AND run.tenant_id = :tenantId
                              AND run.project_id = :projectId
                              AND run.session_id = :sessionId
                              AND run.route_journey IN (
                                  'J1_REQUIREMENTS_TO_TESTS','J2_IMPACT_REGRESSION',
                                  'J3_FAILURE_TRIAGE','J4_EXPLORATORY_UI',
                                  'J5_SECURITY_REVIEW','J6_TEST_DATA')
                        ), eligible AS (
                            SELECT candidates.*,
                                   row_number() OVER (
                                     PARTITION BY journey_source
                                     ORDER BY completed_at DESC, run_id) AS source_rank
                            FROM candidates
                            WHERE agent_j7_source_run_is_eligible(
                                run_id, journey_source, :workspaceId, :tenantId,
                                :projectId, :sessionId, statement_timestamp())
                        )
                        SELECT journey_source, run_id, started_at, completed_at
                        FROM eligible
                        WHERE source_rank <= 50
                        ORDER BY journey_source, completed_at DESC, run_id
                        """)
                .bind("workspaceId", exactScope.workspaceId())
                .bind("tenantId", exactScope.tenantId())
                .bind("projectId", exactScope.projectId())
                .bind("sessionId", exactScope.sessionId())
                .map((row, metadata) -> {
                    JourneySource source = JourneySource.valueOf(required(
                            row.get("journey_source", String.class), "journey_source"));
                    return new SourceRunOption(
                            source, sourceLabel(source),
                            required(row.get("run_id", UUID.class), "run_id"),
                            required(row.get("started_at", Instant.class), "started_at"),
                            required(row.get("completed_at", Instant.class), "completed_at"));
                })
                .all();
    }

    @Override
    public Mono<CaptureView> create(CreateCommand command) {
        CreateCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                        SELECT capture_id
                        FROM create_agent_j7_release_context_capture(
                            :captureId, :runId,
                            :candidateStepId, :candidateTaskId, :candidateArtifactId,
                            :candidateReceiptId, :candidateEvidenceId,
                            :qualityStepId, :qualityTaskId, :qualityArtifactId,
                            :qualityReceiptId, :qualityEvidenceId,
                            :workspaceId, :tenantId, :projectId, :sessionId,
                            :releaseId, :releaseVersion, :candidateId, :environment,
                            CAST(:sourceRuns AS JSONB), :requestedBy, :idempotencyKey)
                        """)
                .bind("captureId", value.captureId())
                .bind("runId", value.runId())
                .bind("candidateStepId", value.candidateStepId())
                .bind("candidateTaskId", value.candidateTaskId())
                .bind("candidateArtifactId", value.candidateArtifactId())
                .bind("candidateReceiptId", value.candidateReceiptId())
                .bind("candidateEvidenceId", value.candidateEvidenceId())
                .bind("qualityStepId", value.qualityStepId())
                .bind("qualityTaskId", value.qualityTaskId())
                .bind("qualityArtifactId", value.qualityArtifactId())
                .bind("qualityReceiptId", value.qualityReceiptId())
                .bind("qualityEvidenceId", value.qualityEvidenceId())
                .bind("workspaceId", value.scope().workspaceId())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("releaseId", value.releaseId())
                .bind("releaseVersion", value.releaseVersion())
                .bind("candidateId", value.candidateId())
                .bind("environment", value.environment())
                .bind("sourceRuns", Json.of(sourceRunsJson(value.sourceRuns())))
                .bind("requestedBy", value.requestedBy())
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> required(row.get("capture_id", UUID.class), "capture_id"))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J7_RELEASE_CONTEXT_CAPTURE_NOT_CREATED")))
                .flatMap(captureId -> find(value.scope(), captureId));
    }

    @Override
    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        UUID exactCaptureId = Objects.requireNonNull(captureId, "captureId");
        return database.sql("""
                        SELECT capture.capture_id, capture.workspace_id,
                               capture.release_id, capture.release_version,
                               capture.candidate_id, capture.environment,
                               capture.source_revision, capture.as_of,
                               capture.source_runs_json::TEXT AS source_runs_json,
                               capture.source_receipt_set_hash, capture.requested_by,
                               capture.candidate_artifact_id, capture.candidate_evidence_id,
                               capture.quality_artifact_id, capture.quality_evidence_id,
                               capture.created_at, capture.completed_at,
                               candidate.payload_json AS candidate_payload,
                               quality.payload_json AS quality_payload
                        FROM agent_j7_release_context_captures capture
                        JOIN agent_task_workspace_execution_artifacts candidate
                          ON candidate.artifact_id = capture.candidate_artifact_id
                         AND candidate.run_id = capture.run_id
                         AND candidate.step_id = capture.candidate_step_id
                         AND candidate.task_id = capture.candidate_task_id
                         AND candidate.workspace_id = capture.workspace_id
                         AND candidate.tenant_id = capture.tenant_id
                         AND candidate.project_id = capture.project_id
                         AND candidate.session_id = capture.session_id
                         AND candidate.artifact_type = 'qa.context.release-candidate'
                         AND candidate.content_hash = encode(digest(
                              convert_to(candidate.payload_json, 'UTF8'), 'sha256'), 'hex')
                         AND candidate.content_size = octet_length(
                              convert_to(candidate.payload_json, 'UTF8'))
                        JOIN agent_task_workspace_step_receipts candidate_receipt
                          ON candidate_receipt.receipt_id = capture.candidate_receipt_id
                         AND candidate_receipt.run_id = capture.run_id
                         AND candidate_receipt.step_id = capture.candidate_step_id
                         AND candidate_receipt.task_id = capture.candidate_task_id
                         AND candidate_receipt.outcome = 'SUCCEEDED'
                         AND candidate_receipt.exit_code = 0
                         AND candidate_receipt.output_hash = candidate.content_hash
                         AND candidate_receipt.receipt_digest = encode(digest(
                              convert_to(candidate_receipt.receipt_json, 'UTF8'), 'sha256'), 'hex')
                         AND EXISTS (
                              SELECT 1 FROM jsonb_array_elements(
                                  candidate_receipt.artifacts_json::JSONB) claim
                              WHERE claim ->> 'artifactId' = candidate.artifact_id::TEXT
                                AND claim ->> 'artifactType' = candidate.artifact_type
                                AND claim ->> 'contentHash' = candidate.content_hash
                                AND (claim ->> 'size')::BIGINT = candidate.content_size)
                        JOIN agent_task_workspace_evidence_receipts candidate_evidence
                          ON candidate_evidence.id = capture.candidate_evidence_id
                         AND candidate_evidence.execution_receipt_id = candidate_receipt.receipt_id
                         AND candidate_evidence.evidence_kind = 'CONTEXT'
                         AND candidate_evidence.origin = 'EXECUTION_RECEIPT'
                         AND candidate_evidence.integrity = 'VERIFIED'
                         AND candidate_evidence.result_status = 'PASSED'
                         AND candidate_evidence.content_hash = candidate.content_hash
                         AND candidate_evidence.source_receipt_digest = candidate_receipt.receipt_digest
                         AND candidate_evidence.verified_at = candidate_receipt.verified_at
                        JOIN agent_task_workspace_execution_artifacts quality
                          ON quality.artifact_id = capture.quality_artifact_id
                         AND quality.run_id = capture.run_id
                         AND quality.step_id = capture.quality_step_id
                         AND quality.task_id = capture.quality_task_id
                         AND quality.workspace_id = capture.workspace_id
                         AND quality.tenant_id = capture.tenant_id
                         AND quality.project_id = capture.project_id
                         AND quality.session_id = capture.session_id
                         AND quality.artifact_type = 'qa.context.quality-evidence'
                         AND quality.content_hash = encode(digest(
                              convert_to(quality.payload_json, 'UTF8'), 'sha256'), 'hex')
                         AND quality.content_size = octet_length(
                              convert_to(quality.payload_json, 'UTF8'))
                        JOIN agent_task_workspace_step_receipts quality_receipt
                          ON quality_receipt.receipt_id = capture.quality_receipt_id
                         AND quality_receipt.run_id = capture.run_id
                         AND quality_receipt.step_id = capture.quality_step_id
                         AND quality_receipt.task_id = capture.quality_task_id
                         AND quality_receipt.outcome = 'SUCCEEDED'
                         AND quality_receipt.exit_code = 0
                         AND quality_receipt.output_hash = quality.content_hash
                         AND quality_receipt.receipt_digest = encode(digest(
                              convert_to(quality_receipt.receipt_json, 'UTF8'), 'sha256'), 'hex')
                         AND EXISTS (
                              SELECT 1 FROM jsonb_array_elements(
                                  quality_receipt.artifacts_json::JSONB) claim
                              WHERE claim ->> 'artifactId' = quality.artifact_id::TEXT
                                AND claim ->> 'artifactType' = quality.artifact_type
                                AND claim ->> 'contentHash' = quality.content_hash
                                AND (claim ->> 'size')::BIGINT = quality.content_size)
                        JOIN agent_task_workspace_evidence_receipts quality_evidence
                          ON quality_evidence.id = capture.quality_evidence_id
                         AND quality_evidence.execution_receipt_id = quality_receipt.receipt_id
                         AND quality_evidence.evidence_kind = 'CONTEXT'
                         AND quality_evidence.origin = 'EXECUTION_RECEIPT'
                         AND quality_evidence.integrity = 'VERIFIED'
                         AND quality_evidence.result_status = 'PASSED'
                         AND quality_evidence.content_hash = quality.content_hash
                         AND quality_evidence.source_receipt_digest = quality_receipt.receipt_digest
                         AND quality_evidence.verified_at = quality_receipt.verified_at
                        JOIN agent_task_workspace_execution_artifacts change_set
                          ON change_set.artifact_id = capture.change_set_artifact_id
                         AND change_set.workspace_id = capture.workspace_id
                         AND change_set.tenant_id = capture.tenant_id
                         AND change_set.project_id = capture.project_id
                         AND change_set.session_id = capture.session_id
                         AND change_set.artifact_type = 'qa.context.change-set'
                         AND change_set.content_hash = capture.change_set_content_hash
                        JOIN agent_task_workspace_evidence_receipts change_set_evidence
                          ON change_set_evidence.id = capture.change_set_evidence_id
                         AND change_set_evidence.workspace_id = capture.workspace_id
                         AND change_set_evidence.integrity = 'VERIFIED'
                         AND change_set_evidence.evidence_kind = 'CONTEXT'
                        WHERE capture.capture_id = :captureId
                          AND capture.workspace_id = :workspaceId
                          AND capture.tenant_id = :tenantId
                          AND capture.project_id = :projectId
                          AND capture.session_id = :sessionId
                          AND capture.source_revision = agent_j7_verified_j2_source_revision(
                              (capture.source_runs_json ->> 'J2_REGRESSION')::UUID,
                              capture.workspace_id, capture.tenant_id,
                              capture.project_id, capture.session_id, capture.as_of)
                          AND (SELECT COUNT(*)
                               FROM agent_j7_release_context_source_runs binding
                               WHERE binding.capture_id = capture.capture_id) = 6
                          AND NOT EXISTS (
                              SELECT 1
                              FROM agent_j7_release_context_source_runs binding
                              WHERE binding.capture_id = capture.capture_id
                                AND (binding.route_journey <>
                                     agent_j7_expected_source_route(binding.journey_source)
                                     OR binding.run_receipt_set_hash <>
                                        agent_j7_source_run_receipt_set_hash(binding.source_run_id)
                                     OR NOT agent_j7_source_run_is_eligible(
                                        binding.source_run_id, binding.journey_source,
                                        capture.workspace_id, capture.tenant_id,
                                        capture.project_id, capture.session_id, capture.as_of)))
                        """)
                .bind("captureId", exactCaptureId)
                .bind("workspaceId", exactScope.workspaceId())
                .bind("tenantId", exactScope.tenantId())
                .bind("projectId", exactScope.projectId())
                .bind("sessionId", exactScope.sessionId())
                .map((row, metadata) -> new CaptureRow(
                        required(row.get("capture_id", UUID.class), "capture_id"),
                        required(row.get("workspace_id", UUID.class), "workspace_id"),
                        required(row.get("release_id", String.class), "release_id"),
                        required(row.get("release_version", String.class), "release_version"),
                        required(row.get("candidate_id", String.class), "candidate_id"),
                        required(row.get("environment", String.class), "environment"),
                        required(row.get("source_revision", String.class), "source_revision"),
                        required(row.get("as_of", Instant.class), "as_of"),
                        required(row.get("source_runs_json", String.class), "source_runs_json"),
                        required(row.get("source_receipt_set_hash", String.class),
                                "source_receipt_set_hash"),
                        required(row.get("requested_by", String.class), "requested_by"),
                        required(row.get("candidate_artifact_id", UUID.class),
                                "candidate_artifact_id"),
                        required(row.get("candidate_evidence_id", UUID.class),
                                "candidate_evidence_id"),
                        required(row.get("quality_artifact_id", UUID.class),
                                "quality_artifact_id"),
                        required(row.get("quality_evidence_id", UUID.class),
                                "quality_evidence_id"),
                        required(row.get("candidate_payload", String.class), "candidate_payload"),
                        required(row.get("quality_payload", String.class), "quality_payload"),
                        required(row.get("created_at", Instant.class), "created_at"),
                        required(row.get("completed_at", Instant.class), "completed_at")))
                .one()
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J7_RELEASE_CONTEXT_CAPTURE_NOT_FOUND")))
                .flatMap(row -> sourceRuns(exactScope, row.captureId())
                        .collectList()
                        .map(runs -> view(row, runs)));
    }

    @Override
    public Mono<CaptureView> findByAssistantRun(AssistantScope scope, UUID assistantRunId) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        UUID exactAssistantRunId = Objects.requireNonNull(assistantRunId, "assistantRunId");
        return database.sql("""
                        SELECT DISTINCT capture.capture_id
                        FROM agent_qa_assistant_run_bindings assistant
                        JOIN agent_j7_release_context_captures capture
                          ON capture.workspace_id = assistant.workspace_id
                         AND capture.tenant_id = assistant.tenant_id
                         AND capture.project_id = assistant.project_id
                         AND capture.session_id = assistant.session_id
                        WHERE assistant.assistant_run_id = :assistantRunId
                          AND assistant.workspace_id = :workspaceId
                          AND assistant.tenant_id = :tenantId
                          AND assistant.project_id = :projectId
                          AND assistant.session_id = :sessionId
                          AND EXISTS (
                              SELECT 1
                              FROM agent_task_workspace_run_steps step,
                                   LATERAL jsonb_array_elements(
                                     agent_j7_safe_jsonb(step.input_payload_json)
                                     #> '{workspaceJourneyAuthority,contextReferences}') reference
                              WHERE step.run_id = assistant.workspace_run_id
                                AND reference ->> 'kind' = 'RELEASE_CANDIDATE'
                                AND reference ->> 'artifactRef' = capture.candidate_artifact_id::TEXT
                                AND reference ->> 'artifactId' = capture.candidate_artifact_id::TEXT
                                AND reference ->> 'artifactType' = 'qa.context.release-candidate'
                                AND (reference ->> 'schemaVersion')::INTEGER = 1
                                AND reference ->> 'evidenceId' = capture.candidate_evidence_id::TEXT)
                          AND EXISTS (
                              SELECT 1
                              FROM agent_task_workspace_run_steps step,
                                   LATERAL jsonb_array_elements(
                                     agent_j7_safe_jsonb(step.input_payload_json)
                                     #> '{workspaceJourneyAuthority,contextReferences}') reference
                              WHERE step.run_id = assistant.workspace_run_id
                                AND reference ->> 'kind' = 'QUALITY_EVIDENCE'
                                AND reference ->> 'artifactRef' = capture.quality_artifact_id::TEXT
                                AND reference ->> 'artifactId' = capture.quality_artifact_id::TEXT
                                AND reference ->> 'artifactType' = 'qa.context.quality-evidence'
                                AND (reference ->> 'schemaVersion')::INTEGER = 1
                                AND reference ->> 'evidenceId' = capture.quality_evidence_id::TEXT)
                        """)
                .bind("assistantRunId", exactAssistantRunId)
                .bind("workspaceId", exactScope.workspaceId())
                .bind("tenantId", exactScope.tenantId())
                .bind("projectId", exactScope.projectId())
                .bind("sessionId", exactScope.sessionId())
                .map((row, metadata) -> required(row.get("capture_id", UUID.class), "capture_id"))
                .one()
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J7_RELEASE_CONTEXT_FOR_ASSISTANT_RUN_NOT_FOUND")))
                .flatMap(captureId -> find(exactScope, captureId));
    }

    private Flux<SelectedSourceRun> sourceRuns(AssistantScope scope, UUID captureId) {
        return database.sql("""
                        SELECT binding.journey_source, binding.source_run_id,
                               binding.completed_at
                        FROM agent_j7_release_context_source_runs binding
                        JOIN agent_j7_release_context_captures capture
                          ON capture.capture_id = binding.capture_id
                        WHERE binding.capture_id = :captureId
                          AND capture.workspace_id = :workspaceId
                          AND capture.tenant_id = :tenantId
                          AND capture.project_id = :projectId
                          AND capture.session_id = :sessionId
                        ORDER BY binding.journey_source
                        """)
                .bind("captureId", captureId)
                .bind("workspaceId", scope.workspaceId())
                .bind("tenantId", scope.tenantId())
                .bind("projectId", scope.projectId())
                .bind("sessionId", scope.sessionId())
                .map((row, metadata) -> new SelectedSourceRun(
                        JourneySource.valueOf(required(
                                row.get("journey_source", String.class), "journey_source")),
                        required(row.get("source_run_id", UUID.class), "source_run_id"),
                        required(row.get("completed_at", Instant.class), "completed_at")))
                .all();
    }

    private CaptureView view(CaptureRow row, List<SelectedSourceRun> sourceRuns) {
        Map<JourneySource, UUID> selected = parseSourceRunObject(row.sourceRunsJson());
        if (sourceRuns.size() != JourneySource.values().length
                || sourceRuns.stream().anyMatch(run -> !run.runId().equals(selected.get(run.source())))) {
            throw new SecurityException("J7_RELEASE_CONTEXT_SOURCE_BINDING_MISMATCH");
        }
        validatePayloads(row, selected);
        List<ContextClaim> claims = List.of(
                new ContextClaim(ContextKind.RELEASE_CANDIDATE,
                        row.candidateArtifactId().toString(),
                        row.candidateEvidenceId().toString(), 1),
                new ContextClaim(ContextKind.QUALITY_EVIDENCE,
                        row.qualityArtifactId().toString(),
                        row.qualityEvidenceId().toString(), 1));
        return new CaptureView(
                row.captureId(), row.workspaceId(), row.releaseId(), row.releaseVersion(),
                row.candidateId(), row.environment(), row.sourceRevision(), row.asOf(),
                sourceRuns, row.sourceReceiptSetHash(), row.requestedBy(), claims,
                row.createdAt(), row.completedAt());
    }

    private void validatePayloads(CaptureRow row, Map<JourneySource, UUID> selected) {
        JsonNode candidate = parse(row.candidatePayload());
        if (!candidate.isObject() || !fields(candidate).equals(CANDIDATE_FIELDS)
                || !CANDIDATE_SCHEMA.equals(text(candidate, "schemaVersion"))
                || !row.releaseId().equals(text(candidate, "releaseId"))
                || !row.releaseVersion().equals(text(candidate, "releaseVersion"))
                || !row.candidateId().equals(text(candidate, "candidateId"))
                || !row.environment().equals(text(candidate, "environment"))
                || !row.sourceRevision().equals(text(candidate, "sourceRevision"))
                || !row.asOf().equals(Instant.parse(text(candidate, "asOf")))) {
            throw new SecurityException("J7_RELEASE_CANDIDATE_CONTEXT_MISMATCH");
        }
        JsonNode quality = parse(row.qualityPayload());
        if (!quality.isObject() || !fields(quality).equals(QUALITY_FIELDS)
                || !QUALITY_SCHEMA.equals(text(quality, "schemaVersion"))
                || !quality.path("sourceRuns").isArray()
                || quality.path("sourceRuns").size() != JourneySource.values().length) {
            throw new SecurityException("J7_QUALITY_EVIDENCE_CONTEXT_MISMATCH");
        }
        EnumMap<JourneySource, UUID> payloadRuns = new EnumMap<>(JourneySource.class);
        for (JsonNode item : quality.path("sourceRuns")) {
            if (!item.isObject() || !fields(item).equals(SOURCE_RUN_FIELDS)) {
                throw new SecurityException("J7_QUALITY_EVIDENCE_CONTEXT_MISMATCH");
            }
            JourneySource source = JourneySource.valueOf(text(item, "source"));
            UUID runId = UUID.fromString(text(item, "runId"));
            if (payloadRuns.put(source, runId) != null) {
                throw new SecurityException("J7_QUALITY_EVIDENCE_CONTEXT_MISMATCH");
            }
        }
        if (!payloadRuns.equals(selected)) {
            throw new SecurityException("J7_QUALITY_EVIDENCE_SOURCE_BINDING_MISMATCH");
        }
    }

    private Map<JourneySource, UUID> parseSourceRunObject(String json) {
        JsonNode object = parse(json);
        if (!object.isObject() || fields(object).size() != JourneySource.values().length) {
            throw new SecurityException("J7_RELEASE_CONTEXT_SOURCE_RUNS_INVALID");
        }
        EnumMap<JourneySource, UUID> result = new EnumMap<>(JourneySource.class);
        for (JourneySource source : JourneySource.values()) {
            JsonNode value = object.get(source.name());
            if (value == null || !value.isTextual()) {
                throw new SecurityException("J7_RELEASE_CONTEXT_SOURCE_RUNS_INVALID");
            }
            result.put(source, UUID.fromString(value.textValue()));
        }
        if (result.values().stream().distinct().count() != JourneySource.values().length) {
            throw new SecurityException("J7_RELEASE_CONTEXT_SOURCE_RUNS_INVALID");
        }
        return Map.copyOf(result);
    }

    private String sourceRunsJson(Map<JourneySource, UUID> sourceRuns) {
        try {
            Map<String, String> ordered = new LinkedHashMap<>();
            for (JourneySource source : JourneySource.values()) {
                ordered.put(source.name(), sourceRuns.get(source).toString());
            }
            return mapper.writeValueAsString(ordered);
        } catch (Exception error) {
            throw new IllegalArgumentException("J7_RELEASE_CONTEXT_SOURCE_RUNS_INVALID", error);
        }
    }

    private JsonNode parse(String json) {
        try {
            return mapper.readTree(json);
        } catch (Exception error) {
            throw new SecurityException("J7_RELEASE_CONTEXT_JSON_INVALID", error);
        }
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new SecurityException("J7_RELEASE_CONTEXT_FIELD_INVALID:" + field);
        }
        return value.textValue();
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalStateException("J7_RELEASE_CONTEXT_DATABASE_VALUE_MISSING:" + field);
        }
        return value;
    }

    private record CaptureRow(
            UUID captureId,
            UUID workspaceId,
            String releaseId,
            String releaseVersion,
            String candidateId,
            String environment,
            String sourceRevision,
            Instant asOf,
            String sourceRunsJson,
            String sourceReceiptSetHash,
            String requestedBy,
            UUID candidateArtifactId,
            UUID candidateEvidenceId,
            UUID qualityArtifactId,
            UUID qualityEvidenceId,
            String candidatePayload,
            String qualityPayload,
            Instant createdAt,
            Instant completedAt
    ) {
    }
}
