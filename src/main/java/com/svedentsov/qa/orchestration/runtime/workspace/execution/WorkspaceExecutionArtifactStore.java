package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Durable, append-only storage used to prove the exact output of a workspace step. */
@Component
public final class WorkspaceExecutionArtifactStore {

    private static final int MAX_PAYLOAD_BYTES = 1_048_576;

    private final DatabaseClient databaseClient;

    public WorkspaceExecutionArtifactStore(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    public Mono<StoredArtifact> store(StoreCommand command) {
        StoreCommand value = Objects.requireNonNull(command, "command");
        byte[] bytes = value.payloadJson().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_PAYLOAD_BYTES) {
            return Mono.error(rejected("Workspace result artifact exceeds 1048576 UTF-8 bytes"));
        }
        String contentHash = WorkspaceExecutionSnapshotHasher.sha256(value.payloadJson());
        return databaseClient.sql("""
                        INSERT INTO agent_task_workspace_execution_artifacts(
                            artifact_id, workspace_id, board_id, run_id, step_id, task_id,
                            tenant_id, project_id, session_id, artifact_type,
                            content_hash, content_size, payload_json, created_at
                        ) VALUES (
                            :artifactId, :workspaceId, :boardId, :runId, :stepId, :taskId,
                            :tenantId, :projectId, :sessionId, :artifactType,
                            :contentHash, :contentSize, :payloadJson, :createdAt
                        )
                        ON CONFLICT (artifact_id) DO NOTHING
                        """)
                .bind("artifactId", value.artifactId())
                .bind("workspaceId", value.workspaceId())
                .bind("boardId", value.boardId())
                .bind("runId", value.runId())
                .bind("stepId", value.stepId())
                .bind("taskId", value.taskId())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("artifactType", value.artifactType())
                .bind("contentHash", contentHash)
                .bind("contentSize", (long) bytes.length)
                .bind("payloadJson", value.payloadJson())
                .bind("createdAt", value.createdAt())
                .fetch().rowsUpdated()
                .then(find(value.artifactId()))
                .switchIfEmpty(Mono.error(rejected("Workspace result artifact was not stored")))
                .flatMap(stored -> stored.matches(value, contentHash, bytes.length)
                        ? Mono.just(stored)
                        : Mono.error(rejected("Workspace artifact id is already bound to different content")))
                .onErrorMap(error -> error instanceof WorkspaceExecutionException
                        ? error : rejected("Workspace result artifact could not be stored", error));
    }

    public Mono<StoredArtifact> find(UUID artifactId) {
        if (artifactId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT artifact_id, workspace_id, board_id, run_id, step_id, task_id,
                               tenant_id, project_id, session_id, artifact_type,
                               content_hash, content_size, payload_json, created_at
                        FROM agent_task_workspace_execution_artifacts
                        WHERE artifact_id = :artifactId
                        """)
                .bind("artifactId", artifactId)
                .map((row, metadata) -> new StoredArtifact(
                        row.get("artifact_id", UUID.class),
                        row.get("workspace_id", UUID.class),
                        row.get("board_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("step_id", UUID.class),
                        row.get("task_id", UUID.class),
                        row.get("tenant_id", String.class),
                        row.get("project_id", UUID.class),
                        row.get("session_id", UUID.class),
                        row.get("artifact_type", String.class),
                        row.get("content_hash", String.class),
                        Objects.requireNonNullElse(row.get("content_size", Long.class), -1L),
                        row.get("payload_json", String.class),
                        row.get("created_at", Instant.class)))
                .one();
    }

    public record StoreCommand(
            UUID artifactId,
            UUID workspaceId,
            UUID boardId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            WorkspaceExecutionContracts.Scope scope,
            String artifactType,
            String payloadJson,
            Instant createdAt
    ) {
        public StoreCommand {
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(boardId, "boardId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(stepId, "stepId");
            Objects.requireNonNull(taskId, "taskId");
            Objects.requireNonNull(scope, "scope");
            artifactType = required(artifactType, "artifactType");
            payloadJson = required(payloadJson, "payloadJson");
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record StoredArtifact(
            UUID artifactId,
            UUID workspaceId,
            UUID boardId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String artifactType,
            String contentHash,
            long contentSize,
            String payloadJson,
            Instant createdAt
    ) {
        boolean matches(StoreCommand command, String expectedHash, long expectedSize) {
            return artifactId.equals(command.artifactId())
                    && workspaceId.equals(command.workspaceId())
                    && boardId.equals(command.boardId())
                    && runId.equals(command.runId())
                    && stepId.equals(command.stepId())
                    && taskId.equals(command.taskId())
                    && tenantId.equals(command.scope().tenantId())
                    && projectId.equals(command.scope().projectId())
                    && sessionId.equals(command.scope().sessionId())
                    && artifactType.equals(command.artifactType())
                    && contentHash.equals(expectedHash)
                    && contentSize == expectedSize
                    && payloadJson.equals(command.payloadJson());
        }

        public WorkspaceExecutionContracts.ArtifactClaim claim() {
            return new WorkspaceExecutionContracts.ArtifactClaim(
                    artifactId, artifactType, contentHash, contentSize);
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private WorkspaceExecutionException rejected(String message) {
        return rejected(message, null);
    }

    private WorkspaceExecutionException rejected(String message, Throwable cause) {
        return new WorkspaceExecutionException(
                WorkspaceExecutionFailureCode.RECEIPT_REJECTED, message, cause);
    }
}
