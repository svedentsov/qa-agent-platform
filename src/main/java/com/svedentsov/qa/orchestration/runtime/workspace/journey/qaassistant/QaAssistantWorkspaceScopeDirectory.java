package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;

/** Находит серверную область существующего рабочего окружения без доверия параметрам страницы. */
@Component
public final class QaAssistantWorkspaceScopeDirectory {

    private final DatabaseClient databaseClient;

    public QaAssistantWorkspaceScopeDirectory(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    public Mono<AssistantScope> resolve(UUID workspaceId) {
        UUID id = Objects.requireNonNull(workspaceId, "workspaceId");
        return databaseClient.sql("""
                SELECT board.tenant_id, board.project_id, board.session_id
                FROM agent_task_workspaces workspace
                JOIN agent_runtime_task_boards board ON board.id = workspace.task_board_id
                JOIN agent_runtime_tasks task
                  ON task.id = workspace.task_id
                 AND task.board_id = board.id
                WHERE workspace.id = :workspaceId
                  AND NULLIF(BTRIM(board.tenant_id), '') IS NOT NULL
                  AND board.project_id IS NOT NULL
                  AND board.session_id IS NOT NULL
                """)
                .bind("workspaceId", id)
                .map((row, metadata) -> new AssistantScope(
                        required(row.get("tenant_id", String.class), "tenant_id"),
                        required(row.get("project_id", UUID.class), "project_id"),
                        required(row.get("session_id", UUID.class), "session_id"),
                        id
                ))
                .one()
                .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                        "QA_ASSISTANT_WORKSPACE_SCOPE_NOT_FOUND")));
    }

    /**
     * Возвращает только те рабочие задачи, для которых сервер может однозначно
     * вывести полную область доступа. Неполные и несогласованные связи не
     * становятся вариантами выбора в пользовательском интерфейсе.
     */
    public Flux<WorkspaceScopeOption> list() {
        return databaseClient.sql("""
                SELECT board.tenant_id,
                       board.project_id,
                       board.session_id,
                       workspace.id AS workspace_id,
                       workspace.task_title,
                       workspace.status,
                       workspace.updated_at
                FROM agent_task_workspaces workspace
                JOIN agent_runtime_task_boards board ON board.id = workspace.task_board_id
                JOIN agent_runtime_tasks task
                  ON task.id = workspace.task_id
                 AND task.board_id = board.id
                WHERE NULLIF(BTRIM(board.tenant_id), '') IS NOT NULL
                  AND board.project_id IS NOT NULL
                  AND board.session_id IS NOT NULL
                ORDER BY workspace.updated_at DESC, workspace.id
                """)
            .map((row, metadata) -> new WorkspaceScopeOption(
                required(row.get("tenant_id", String.class), "tenant_id"),
                required(row.get("project_id", UUID.class), "project_id"),
                required(row.get("session_id", UUID.class), "session_id"),
                required(row.get("workspace_id", UUID.class), "workspace_id"),
                row.get("task_title", String.class),
                required(row.get("status", String.class), "status"),
                required(row.get("updated_at", Instant.class), "updated_at")
            ))
            .all();
    }

    public record WorkspaceScopeOption(
        String tenantId,
        UUID projectId,
        UUID sessionId,
        UUID workspaceId,
        String taskTitle,
        String status,
        Instant updatedAt
    ) {
        public WorkspaceScopeOption {
            if (tenantId == null || tenantId.isBlank()) {
                throw new IllegalArgumentException("tenantId is required");
            }
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(workspaceId, "workspaceId");
            if (status == null || status.isBlank()) {
                throw new IllegalArgumentException("status is required");
            }
            Objects.requireNonNull(updatedAt, "updatedAt");
        }

        AssistantScope scope() {
            return new AssistantScope(tenantId, projectId, sessionId, workspaceId);
        }
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalStateException("QA_ASSISTANT_DATABASE_VALUE_MISSING:" + field);
        }
        return value;
    }
}
