package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceMergeReadinessMigrationContractTest {

    @Test
    void v365DefinesImmutableFailClosedManualMergeDecisions() throws IOException {
        String path = "/db/migration/V365__Create_workspace_merge_readiness_decisions.sql";
        String sql;
        try (var stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(java.util.Locale.ROOT);
        }

        assertThat(sql)
            .contains("create table if not exists agent_task_workspace_merge_readiness_decisions")
            .contains("unique (workspace_id, run_id, input_fingerprint)")
            .contains("automatic_merge_enabled = false")
            .contains("disabled_until_ga")
            .contains("workspace_readiness_scm_hash")
            .contains("workspace_readiness_hash_text(run_record.route_snapshot_json)")
            .contains("workspace_readiness_hash_text(item.receipt_json)")
            .contains("required_evidence_missing")
            .contains("ui_evidence_missing")
            .contains("requirescodexbrowseruiproof")
            .contains("unknownreasoncodes")
            .contains("status in ('ready', 'blocked', 'unknown')")
            .contains("scm_fact_unknown")
            .contains("check_unknown")
            .contains("defect_open")
            .contains("retest_incomplete")
            .contains("before update or delete")
            .contains("assess_workspace_merge_readiness")
            .doesNotContain("automatic_merge_enabled = true")
            .doesNotContain("on conflict do update");
    }
}
