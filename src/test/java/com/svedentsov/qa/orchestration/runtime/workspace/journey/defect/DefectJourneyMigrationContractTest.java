package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class DefectJourneyMigrationContractTest {

    @Test
    void v366DefinesScopedAppendOnlyStrictTransitions() throws IOException {
        String sql = resource("/db/migration/V366__Create_run_defect_retest_journey.sql")
            .toLowerCase(Locale.ROOT);

        assertThat(sql)
            .contains("create table if not exists agent_workspace_defect_journey_states")
            .contains("references agent_task_workspaces(id) on delete restrict")
            .contains("unique (scope_hash, idempotency_key)")
            .contains("workspace_defect_journey_transition_allowed")
            .contains("when 'reproduced' then p_to in ('defect_approved', 'defect_rejected')")
            .contains("when 'defect_approved' then p_to = 'defect_created'")
            .contains("when 'defect_created' then p_to in ('retest_failed', 'retest_passed')")
            .contains("p_scope_hash <> current_state.scope_hash")
            .contains("p_previous_hash <> current_state.snapshot_hash")
            .contains("defect journey idempotency payload mismatch")
            .contains("document_hash = encode(digest(convert_to(snapshot_json, 'utf8'), 'sha256'), 'hex')")
            .contains("p_document_json is null")
            .contains("verified reproduction cannot be replaced")
            .contains("defect approval cannot be replaced")
            .contains("before update on agent_workspace_defect_journey_states")
            .contains("before delete on agent_workspace_defect_journey_states")
            .contains("is append-only")
            .doesNotContain("on delete cascade", "on conflict do update");
    }

    @Test
    void v388ReservesAnExactHeadBeforeAnyCommandEffectAndCompletesByOwner() throws IOException {
        String sql = resource(
            "/db/migration/V388__Reserve_j3_commands_before_external_actions.sql"
        ).toLowerCase(Locale.ROOT);

        assertThat(sql)
            .contains("create table if not exists agent_workspace_defect_journey_commands")
            .contains("unique (scope_hash, idempotency_key)")
            .contains("unique (journey_id, expected_sequence)")
            .contains("owner_token")
            .contains("reserve_workspace_defect_journey_command")
            .contains("complete_workspace_defect_journey_command")
            .contains("pg_advisory_xact_lock(hashtextextended(p_journey_id::text, 366))")
            .contains("p_expected_sequence <> current_state.sequence + 1")
            .contains("p_expected_previous_hash <> current_state.snapshot_hash")
            .contains("existing_row.requested_at <> p_requested_at")
            .contains("'acquired'::varchar")
            .contains("'in_progress'::varchar")
            .contains("'completed'::varchar")
            .contains("reservation_row.owner_token <> p_owner_token")
            .contains("snapshot_row.previous_snapshot_hash <> reservation_row.expected_previous_snapshot_hash")
            .contains("snapshot_row.command_hash <> reservation_row.command_hash")
            .contains("stored defect journey result does not match its reservation")
            .contains("app.j3_command_reservation_insert_id")
            .contains("app.j3_command_completion_insert_id")
            .contains("get diagnostics call_context = pg_context")
            .contains("before insert on agent_workspace_defect_journey_commands")
            .contains("before insert on agent_workspace_defect_journey_command_completions")
            .contains("before update on agent_workspace_defect_journey_commands")
            .contains("before delete on agent_workspace_defect_journey_command_completions")
            .contains("before truncate on agent_workspace_defect_journey_commands")
            .contains("before truncate on agent_workspace_defect_journey_command_completions")
            .contains("revoke insert, update, delete, truncate")
            .doesNotContain("on conflict do update", "on delete cascade");
    }

    private String resource(String path) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
