package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;

@Component
public final class PostgresQaAssistantWorkspaceScopeVerifier
    implements QaAssistantWorkspaceScopeVerifier {

    private final DatabaseClient databaseClient;

    public PostgresQaAssistantWorkspaceScopeVerifier(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public Mono<Void> verify(AssistantScope scope) {
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1
                    FROM agent_task_workspaces workspace
                    JOIN agent_runtime_task_boards board
                      ON board.id = workspace.task_board_id
                    JOIN agent_runtime_tasks task
                      ON task.id = workspace.task_id
                     AND task.board_id = board.id
                    WHERE workspace.id = :workspaceId
                      AND board.tenant_id = :tenantId
                      AND board.project_id = :projectId
                      AND board.session_id = :sessionId
                ) AS allowed
                """)
            .bind("workspaceId", scope.workspaceId())
            .bind("tenantId", scope.tenantId())
            .bind("projectId", scope.projectId())
            .bind("sessionId", scope.sessionId())
            .map((row, metadata) -> Boolean.TRUE.equals(row.get("allowed", Boolean.class)))
            .one()
            .filter(Boolean::booleanValue)
            .switchIfEmpty(Mono.error(new SecurityException(
                "QA_ASSISTANT_WORKSPACE_SCOPE_DENIED"
            )))
            .then();
    }
}
