package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionException;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionFailureCode;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceTaskCompletionConsumer;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceExecutionEvidenceProjector;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** Applies a terminal durable-run message to the older workspace view exactly once. */
@Component
public class WorkspaceCompletionWorkspaceUpdater implements WorkspaceTaskCompletionConsumer {

    private static final Set<String> FIELDS = Set.of(
            "schemaVersion", "eventId", "runId", "workspaceId", "boardId", "status", "completedAt");
    private static final Set<String> TERMINAL = Set.of(
            "SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT", "SKIPPED");

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private final WorkspaceExecutionEvidenceProjector evidenceProjector;

    public WorkspaceCompletionWorkspaceUpdater(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this(databaseClient, objectMapper, null);
    }

    @Autowired
    public WorkspaceCompletionWorkspaceUpdater(
            DatabaseClient databaseClient,
            ObjectMapper objectMapper,
            WorkspaceExecutionEvidenceProjector evidenceProjector
    ) {
        this.databaseClient = databaseClient;
        this.objectMapper = objectMapper;
        this.evidenceProjector = evidenceProjector;
    }

    @Override
    @Transactional
    public Mono<Void> consume(WorkspaceExecutionContracts.CompletionMessage message) {
        return Mono.defer(() -> {
            ParsedCompletion parsed = parse(message);
            Mono<Void> evidence = evidenceProjector == null
                    ? Mono.empty()
                    : evidenceProjector.projectRun(message.runId()).then();
            return evidence.then(existingEvent(message)
                    .map(existing -> {
                        if (!existing.equals(message.payloadJson())) {
                            throw invalid("Completion event id is already bound to different content");
                        }
                        return true;
                    })
                    .defaultIfEmpty(false)
                    .flatMap(alreadyApplied -> {
                        if (alreadyApplied) {
                            return Mono.empty();
                        }
                        return updateWorkspace(message, parsed)
                                .flatMap(updated -> updated
                                        ? insertEvent(message, parsed)
                                        : Mono.error(invalid(
                                        "Workspace no longer matches the terminal run being delivered")));
                    }));
        });
    }

    private Mono<String> existingEvent(WorkspaceExecutionContracts.CompletionMessage message) {
        return databaseClient.sql("""
                SELECT details_json
                FROM agent_task_workspace_events
                WHERE id = :eventId AND workspace_id = :workspaceId
                """)
                .bind("eventId", message.eventId())
                .bind("workspaceId", message.workspaceId())
                .map((row, metadata) -> row.get("details_json", String.class))
                .one();
    }

    private Mono<Boolean> updateWorkspace(
            WorkspaceExecutionContracts.CompletionMessage message,
            ParsedCompletion completion
    ) {
        boolean succeeded = "SUCCEEDED".equals(completion.status());
        String nextWorkspaceStatus = succeeded ? "CHECKING" : "FAILED";
        String nextRouteStatus = succeeded ? "COMPLETED" : "FAILED";
        String failureType = succeeded ? "" : "WORKSPACE_RUN_" + completion.status();
        String failureMessage = succeeded ? "" : "Durable workspace run finished without success";
        return databaseClient.sql("""
                UPDATE agent_task_workspaces
                SET status = :workspaceStatus,
                    route_status = :routeStatus,
                    failure_type = NULLIF(:failureType, ''),
                    failure_message = NULLIF(:failureMessage, ''),
                    updated_at = clock_timestamp()
                WHERE id = :workspaceId
                  AND task_board_id = :boardId
                  AND last_run_id = :runId
                  AND status = 'RUNNING'
                  AND route_status = 'RUNNING'
                """)
                .bind("workspaceStatus", nextWorkspaceStatus)
                .bind("routeStatus", nextRouteStatus)
                .bind("failureType", failureType)
                .bind("failureMessage", failureMessage)
                .bind("workspaceId", message.workspaceId())
                .bind("boardId", message.boardId())
                .bind("runId", message.runId())
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    private Mono<Void> insertEvent(
            WorkspaceExecutionContracts.CompletionMessage message,
            ParsedCompletion completion
    ) {
        boolean succeeded = "SUCCEEDED".equals(completion.status());
        return databaseClient.sql("""
                INSERT INTO agent_task_workspace_events(
                    id, workspace_id, event_type, actor, reason,
                    status_before, status_after, details_json, evidence_refs_json, created_at
                ) VALUES (
                    :eventId, :workspaceId, :eventType, 'workspace-execution', :reason,
                    'RUNNING', :statusAfter, :detailsJson, '[]', :createdAt
                )
                """)
                .bind("eventId", message.eventId())
                .bind("workspaceId", message.workspaceId())
                .bind("eventType", succeeded ? "WORKSPACE_RUN_COMPLETED" : "WORKSPACE_RUN_FAILED")
                .bind("reason", succeeded
                        ? "Проверенный маршрут завершён; начинается проверка результата."
                        : "Проверенный маршрут завершился без успеха.")
                .bind("statusAfter", succeeded ? "CHECKING" : "FAILED")
                .bind("detailsJson", message.payloadJson())
                .bind("createdAt", completion.completedAt())
                .fetch().rowsUpdated()
                .flatMap(rows -> rows == 1
                        ? Mono.empty()
                        : Mono.error(invalid("Workspace completion event was not stored")));
    }

    private ParsedCompletion parse(WorkspaceExecutionContracts.CompletionMessage message) {
        if (message == null
                || !"WORKSPACE_RUN_COMPLETED".equals(message.eventType())
                || !constantTimeEquals(sha256(message.payloadJson()), message.payloadHash())) {
            throw invalid("Workspace completion message identity or checksum is invalid");
        }
        try {
            JsonNode root = objectMapper.readTree(message.payloadJson());
            if (root == null || !root.isObject() || !fields(root).equals(FIELDS)
                    || !"workspace-completion-v1".equals(text(root, "schemaVersion"))
                    || !message.eventId().equals(uuid(root, "eventId"))
                    || !message.runId().equals(uuid(root, "runId"))
                    || !message.workspaceId().equals(uuid(root, "workspaceId"))
                    || !message.boardId().equals(uuid(root, "boardId"))) {
                throw invalid("Workspace completion payload does not match its envelope");
            }
            String status = text(root, "status");
            if (!TERMINAL.contains(status)) {
                throw invalid("Workspace completion status is not terminal");
            }
            return new ParsedCompletion(status, Instant.parse(text(root, "completedAt")));
        } catch (WorkspaceExecutionException error) {
            throw error;
        } catch (Exception error) {
            throw new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND,
                    "Workspace completion payload is not valid canonical data",
                    error
            );
        }
    }

    private Set<String> fields(JsonNode root) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = root.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String text(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw invalid("Workspace completion field is missing: " + field);
        }
        return value.textValue();
    }

    private UUID uuid(JsonNode root, String field) {
        return UUID.fromString(text(root, field));
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private boolean constantTimeEquals(String expected, String actual) {
        return expected != null && actual != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII),
                actual.getBytes(StandardCharsets.US_ASCII));
    }

    private WorkspaceExecutionException invalid(String message) {
        return new WorkspaceExecutionException(WorkspaceExecutionFailureCode.INVALID_COMMAND, message);
    }

    private record ParsedCompletion(String status, Instant completedAt) {
    }
}
