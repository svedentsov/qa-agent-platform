package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class J3LocalDefectTrackerMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V390__Create_local_j3_platform_defect_tracker.sql";

    @Test
    void createsAtomicImmutableBindingToARealLocalPlatformIssue() throws Exception {
        String sql;
        try (InputStream input = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(input).isNotNull();
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8)
                    .toLowerCase(java.util.Locale.ROOT);
        }

        assertThat(sql)
                .contains("create table if not exists agent_workspace_j3_local_defect_bindings")
                .contains("unique (scope_hash, idempotency_key)")
                .contains("issue_id uuid not null unique references issues(id) on delete restrict")
                .contains("workspace_id uuid not null")
                .contains("references agent_task_workspaces(id) on delete restrict")
                .contains("record_digest = encode(")
                .contains("create or replace function create_local_j3_platform_defect")
                .contains("security definer")
                .contains("insert into issues(")
                .contains("'qa-assistant-j3'")
                .contains("'j3_verified_defect'")
                .contains("local j3 tracker project must equal the scoped project")
                .contains("join agent_runtime_task_boards board")
                .contains("board_tenant_id is distinct from p_tenant_id")
                .contains("board_project_id is distinct from p_project_id")
                .contains("length('j3-scope-v1')::text")
                .contains("p_scope_hash is distinct from v_expected_scope_hash")
                .contains("p_requested_at > clock_timestamp() + interval '5 minutes'")
                .contains("existing.requested_at <> p_requested_at")
                .contains("'requestedat', p_requested_at")
                .contains("p_issue_type is distinct from 'bug'")
                .contains("pg_advisory_xact_lock")
                .contains("current_setting('app.j3_local_defect_binding_insert_id', true)")
                .contains("only through verified boundary")
                .contains("before update on agent_workspace_j3_local_defect_bindings")
                .contains("before delete on agent_workspace_j3_local_defect_bindings")
                .contains("before truncate on agent_workspace_j3_local_defect_bindings")
                .contains("revoke insert, update, delete, truncate")
                .contains("revoke all on function create_local_j3_platform_defect(")
                .contains("revoke all on function guard_local_j3_defect_binding_insert()")
                .doesNotContain("issue_row.status <> 'open'");
    }
}
