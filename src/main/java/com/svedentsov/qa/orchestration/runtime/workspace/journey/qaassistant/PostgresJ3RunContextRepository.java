package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunLocator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.*;

/** Reads the exact append-only artifact/evidence chain created by V393. */
@Component
public final class PostgresJ3RunContextRepository implements J3RunContextRepository {

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresJ3RunContextRepository(DatabaseClient database, ObjectMapper mapper) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper").copy()
                .findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @Override
    public Mono<CaptureView> create(CreateCommand command) {
        CreateCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                        SELECT capture_id
                        FROM create_agent_j3_run_context_capture(
                            :captureId, :runId, :stepId, :taskId,
                            :artifactId, :receiptId, :evidenceId,
                            :workspaceId, :tenantId, :projectId, :sessionId,
                            :sourceRunId, :sourceDigest, :runRef,
                            CAST(:runOption AS JSONB), :payloadJson,
                            :requestedBy, :idempotencyKey
                        )
                        """)
                .bind("captureId", value.captureId())
                .bind("runId", value.runId())
                .bind("stepId", value.stepId())
                .bind("taskId", value.taskId())
                .bind("artifactId", value.artifactId())
                .bind("receiptId", value.receiptId())
                .bind("evidenceId", value.evidenceId())
                .bind("workspaceId", value.scope().workspaceId())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("sourceRunId", value.source().sourceRunId())
                .bind("sourceDigest", value.source().sourceDigest())
                .bind("runRef", value.source().option().runRef())
                .bind("runOption", json(value.source().option()))
                .bind("payloadJson", value.payloadJson())
                .bind("requestedBy", value.requestedBy())
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> required(row, "capture_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException("J3_RUN_CONTEXT_NOT_CREATED")))
                .flatMap(captureId -> find(value.scope(), captureId));
    }

    @Override
    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        AssistantScope exact = Objects.requireNonNull(scope, "scope");
        UUID exactCapture = Objects.requireNonNull(captureId, "captureId");
        return database.sql("""
                        SELECT capture.capture_id, capture.workspace_id, capture.run_ref,
                               capture.run_option_json::TEXT AS run_option_json,
                               capture.requested_by, capture.artifact_id, capture.evidence_id,
                               capture.created_at, capture.completed_at,
                               artifact.artifact_type, artifact.content_hash,
                               evidence.evidence_kind, evidence.integrity,
                               evidence.content_hash AS evidence_content_hash
                        FROM agent_j3_run_context_captures capture
                        JOIN agent_task_workspace_execution_artifacts artifact
                          ON artifact.artifact_id = capture.artifact_id
                         AND artifact.workspace_id = capture.workspace_id
                         AND artifact.run_id = capture.run_id
                         AND artifact.step_id = capture.step_id
                         AND artifact.task_id = capture.task_id
                         AND artifact.tenant_id = capture.tenant_id
                         AND artifact.project_id = capture.project_id
                         AND artifact.session_id = capture.session_id
                        JOIN agent_task_workspace_evidence_receipts evidence
                          ON evidence.id = capture.evidence_id
                         AND evidence.execution_receipt_id = capture.receipt_id
                         AND evidence.workspace_id = capture.workspace_id
                        WHERE capture.capture_id = :captureId
                          AND capture.workspace_id = :workspaceId
                          AND capture.tenant_id = :tenantId
                          AND capture.project_id = :projectId
                          AND capture.session_id = :sessionId
                        """)
                .bind("captureId", exactCapture)
                .bind("workspaceId", exact.workspaceId())
                .bind("tenantId", exact.tenantId())
                .bind("projectId", exact.projectId())
                .bind("sessionId", exact.sessionId())
                .map((row, metadata) -> view(row))
                .one()
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J3_RUN_CONTEXT_CAPTURE_NOT_FOUND")));
    }

    @Override
    public Mono<AuthoritativeRun> findOfficial(RunLocator locator) {
        RunLocator exact = Objects.requireNonNull(locator, "locator");
        if (!PROVIDER.equals(exact.provider()) || exact.attempt() != 1) {
            return Mono.empty();
        }
        UUID captureId;
        try {
            captureId = UUID.fromString(exact.externalRunId());
        } catch (IllegalArgumentException error) {
            return Mono.error(new SecurityException("J3_OFFICIAL_CAPTURE_LOCATOR_INVALID", error));
        }
        return database.sql("""
                        SELECT capture.payload_json, capture.source_digest,
                               artifact.content_hash, evidence.content_hash AS evidence_hash,
                               evidence.integrity, evidence.evidence_kind
                        FROM agent_j3_run_context_captures capture
                        JOIN agent_task_workspace_execution_artifacts artifact
                          ON artifact.artifact_id = capture.artifact_id
                         AND artifact.payload_json = capture.payload_json
                        JOIN agent_task_workspace_evidence_receipts evidence
                          ON evidence.id = capture.evidence_id
                         AND evidence.execution_receipt_id = capture.receipt_id
                        WHERE capture.capture_id = :captureId
                          AND capture.project_id::TEXT = :projectId
                        """)
                .bind("captureId", captureId)
                .bind("projectId", exact.project())
                .map((row, metadata) -> authoritative(row, exact))
                .one();
    }

    private CaptureView view(Row row) {
        String artifactType = required(row, "artifact_type", String.class);
        String artifactHash = required(row, "content_hash", String.class);
        if (!ARTIFACT_TYPE.equals(artifactType)
                || !"CONTEXT".equals(required(row, "evidence_kind", String.class))
                || !"VERIFIED".equals(required(row, "integrity", String.class))
                || !artifactHash.equals(required(row, "evidence_content_hash", String.class))) {
            throw new SecurityException("J3_RUN_CONTEXT_EVIDENCE_CHAIN_INVALID");
        }
        OfficialRunOption option = read(
                required(row, "run_option_json", String.class), OfficialRunOption.class);
        UUID artifactId = required(row, "artifact_id", UUID.class);
        UUID evidenceId = required(row, "evidence_id", UUID.class);
        ContextClaim claim = new ContextClaim(
                ContextKind.TEST_RUN_RECEIPT, artifactId.toString(), evidenceId.toString(), 1);
        return new CaptureView(
                required(row, "capture_id", UUID.class),
                required(row, "workspace_id", UUID.class), CaptureStatus.SUCCEEDED,
                option, required(row, "requested_by", String.class), Optional.of(claim),
                Optional.empty(), required(row, "created_at", Instant.class),
                Optional.of(required(row, "completed_at", Instant.class)));
    }

    private AuthoritativeRun authoritative(Row row, RunLocator expected) {
        if (!"VERIFIED".equals(required(row, "integrity", String.class))
                || !"CONTEXT".equals(required(row, "evidence_kind", String.class))
                || !required(row, "content_hash", String.class)
                .equals(required(row, "evidence_hash", String.class))) {
            throw new SecurityException("J3_OFFICIAL_CAPTURE_EVIDENCE_INVALID");
        }
        String payload = required(row, "payload_json", String.class);
        try {
            JsonNode root = mapper.readTree(payload);
            if (root == null || !root.isObject() || root.size() != 2
                    || !ARTIFACT_SCHEMA.equals(root.path("schemaVersion").asText())
                    || !root.path("authoritativeRun").isObject()) {
                throw new SecurityException("J3_OFFICIAL_CAPTURE_PAYLOAD_INVALID");
            }
            AuthoritativeRun run = mapper.treeToValue(
                    root.path("authoritativeRun"), AuthoritativeRun.class);
            if (!run.locator().equals(expected)
                    || !run.resultDigest().equals(required(row, "source_digest", String.class))) {
                throw new SecurityException("J3_OFFICIAL_CAPTURE_BINDING_INVALID");
            }
            return run;
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            throw new SecurityException("J3_OFFICIAL_CAPTURE_DECODING_FAILED", error);
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalArgumentException("J3_RUN_CONTEXT_JSON_INVALID", error);
        }
    }

    private <T> T read(String value, Class<T> type) {
        try {
            return mapper.readValue(value, type);
        } catch (Exception error) {
            throw new IllegalStateException("J3_RUN_CONTEXT_JSON_INVALID", error);
        }
    }

    private static <T> T required(Row row, String field, Class<T> type) {
        T value = row.get(field, type);
        if (value == null) throw new IllegalStateException("J3 database value missing: " + field);
        return value;
    }
}
