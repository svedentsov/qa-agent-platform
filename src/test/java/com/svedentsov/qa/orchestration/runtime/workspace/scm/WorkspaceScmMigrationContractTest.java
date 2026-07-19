package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceScmMigrationContractTest {

    @Test
    void createsImmutableThreeValuedScmSnapshotLedger() throws Exception {
        String sql = resource("/db/migration/V357__Create_workspace_scm_snapshots.sql")
            .toLowerCase(Locale.ROOT);

        assertThat(sql)
            .contains("create table if not exists agent_task_workspace_scm_snapshots")
            .contains("references agent_task_workspaces(id) on delete restrict")
            .contains("check (upstream_status in ('true', 'false', 'unknown'))")
            .contains("check (uncommitted_status in ('true', 'false', 'unknown'))")
            .contains("check (unpushed_status in ('true', 'false', 'unknown'))")
            .contains("snapshot_json ->> 'snapshothash' = snapshot_hash")
            .contains("snapshot_json #>> '{unpushedcommits,status}' = unpushed_status")
            .contains("before update on agent_task_workspace_scm_snapshots")
            .contains("before delete on agent_task_workspace_scm_snapshots")
            .contains("is append-only")
            .doesNotContain("on delete cascade");
    }

    private String resource(String path) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
