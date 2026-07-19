package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeMigrationContractTest {

    @Test
    void runtimeMigrationsUseIdempotentDdlAndIndexes() {
        List<String> migrations = List.of(
                migration("V300__Create_agent_runtime_task_board.sql"),
                migration("V301__Create_agent_runtime_update_proposals.sql"),
                migration("V302__Add_agent_session_memory_vector_indexes.sql"),
                migration("V303__Create_agent_runtime_trajectories.sql"),
                migration("V304__Create_agent_session_lifecycle.sql"),
                migration("V305__Create_agent_async_delegations.sql")
        );

        assertThat(migrations)
                .allSatisfy(sql -> assertThat(sql).contains("IF NOT EXISTS"));
        assertThat(migrations.get(0)).contains(
                "idx_agent_runtime_task_boards_scope",
                "idx_agent_runtime_tasks_board_status",
                "idx_agent_runtime_tasks_profile_status",
                "idx_agent_runtime_task_leases_expires"
        );
        assertThat(migrations.get(1)).contains(
                "idx_agent_runtime_update_proposals_session_status",
                "idx_agent_runtime_update_proposals_scope_status",
                "idx_agent_runtime_update_proposals_target_status"
        );
        assertThat(migrations.get(2)).contains(
                "idx_vector_store_agent_session_memory_session",
                "idx_vector_store_agent_session_memory_message",
                "idx_vector_store_agent_session_memory_role"
        );
        assertThat(migrations.get(3)).contains(
                "idx_agent_runtime_trajectories_session_created",
                "idx_agent_runtime_trajectories_task",
                "idx_agent_runtime_trajectories_status"
        );
        assertThat(migrations.get(4)).contains("idx_agent_session_lifecycle_status_updated");
        assertThat(migrations.get(5)).contains(
                "idx_agent_async_delegations_parent_status",
                "idx_agent_async_delegations_session_status",
                "idx_agent_async_delegations_status_updated"
        );
    }

    @Test
    void taskBoardMigrationMatchesJavaEnums() {
        String sql = migration("V300__Create_agent_runtime_task_board.sql");
        String statusSql = sql
                + migration("V359__Create_durable_workspace_execution.sql")
                + migration("V380__Operationalize_j1_requirement_to_tests.sql");

        assertThat(sql).contains("chk_agent_runtime_tasks_status");
        for (AgentTaskStatus status : AgentTaskStatus.values()) {
            assertThat(statusSql).contains("'" + status.name() + "'");
        }
        assertThat(sql).contains("chk_agent_runtime_tasks_capability_profile");
        for (CapabilityProfile profile : CapabilityProfile.values()) {
            assertThat(sql).contains("'" + profile.name() + "'");
        }
    }

    @Test
    void trajectoryAndLifecycleMigrationsConstrainRuntimeStatuses() {
        String trajectorySql = migration("V303__Create_agent_runtime_trajectories.sql");
        assertThat(trajectorySql).contains("chk_agent_runtime_trajectories_status");
        assertThat(trajectorySql).contains(
                "'COMPLETED'",
                "'FAILED'",
                "'FALLBACK'",
                "'PENDING_APPROVAL'",
                "'RECOVERABLE_FAILURE'"
        );

        String expandedTrajectorySql = migration("V333__Expand_agent_runtime_trajectory_statuses.sql");
        assertThat(expandedTrajectorySql).contains("chk_agent_runtime_trajectories_status");
        for (AgentRuntimeStatus status : AgentRuntimeStatus.values()) {
            assertThat(expandedTrajectorySql).contains("'" + status.name() + "'");
        }
        assertThat(expandedTrajectorySql).contains("'FALLBACK'", "'RECOVERABLE_FAILURE'");

        String lifecycleSql = migration("V304__Create_agent_session_lifecycle.sql");
        assertThat(lifecycleSql).contains("chk_agent_session_lifecycle_status");
        for (AgentSessionLifecycleService.AgentSessionStatus status : AgentSessionLifecycleService.AgentSessionStatus.values()) {
            assertThat(lifecycleSql).contains("'" + status.name() + "'");
        }

        String asyncDelegationSql = migration("V305__Create_agent_async_delegations.sql");
        assertThat(asyncDelegationSql).contains("chk_agent_async_delegations_status");
        for (AgentAsyncDelegationRegistry.Status status : AgentAsyncDelegationRegistry.Status.values()) {
            assertThat(asyncDelegationSql).contains("'" + status.name() + "'");
        }
    }

    @Test
    void runtimeTablesKeepTenantProjectSessionBoundariesOrParentScope() {
        String taskBoardSql = migration("V300__Create_agent_runtime_task_board.sql");
        assertThat(taskBoardSql).contains(
                "tenant_id VARCHAR(120)",
                "project_id UUID",
                "workspace_id VARCHAR(120)",
                "session_id UUID",
                "board_id UUID NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE CASCADE",
                "task_id UUID PRIMARY KEY REFERENCES agent_runtime_tasks(id) ON DELETE CASCADE"
        );

        String proposalSql = migration("V301__Create_agent_runtime_update_proposals.sql");
        assertThat(proposalSql).contains(
                "tenant_id           TEXT",
                "project_id          UUID",
                "workspace_id        TEXT",
                "session_id          UUID",
                "source_execution_id UUID"
        );

        String trajectorySql = migration("V303__Create_agent_runtime_trajectories.sql");
        assertThat(trajectorySql).contains(
                "session_id             UUID                     NOT NULL",
                "task_id                UUID",
                "assistant_message_id   UUID                     NOT NULL UNIQUE"
        );

        String lifecycleSql = migration("V304__Create_agent_session_lifecycle.sql");
        assertThat(lifecycleSql).contains(
                "session_id UUID PRIMARY KEY",
                "active_task_id UUID"
        );

        String asyncDelegationSql = migration("V305__Create_agent_async_delegations.sql");
        assertThat(asyncDelegationSql).contains(
                "handle_id UUID PRIMARY KEY",
                "parent_execution_id UUID",
                "child_execution_id UUID",
                "session_id UUID"
        );
    }

    private String migration(String name) {
        String path = "/db/migration/" + name;
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream)
                    .as("migration resource %s", path)
                    .isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Не удалось прочитать миграцию " + path, error);
        }
    }
}
