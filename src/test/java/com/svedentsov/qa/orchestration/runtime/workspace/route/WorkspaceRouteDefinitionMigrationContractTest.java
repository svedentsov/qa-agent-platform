package com.svedentsov.qa.orchestration.runtime.workspace.route;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceRouteDefinitionMigrationContractTest {

    @Test
    void migrationVersionsSnapshotAndBlocksLegacyExecution() throws IOException {
        String sql = resource("/db/migration/V358__Version_workspace_route_definitions.sql");

        assertThat(sql)
            .contains("route_journey")
            .contains("route_schema_version")
            .contains("route_definition_id")
            .contains("route_definition_version")
            .contains("route_definition_hash")
            .contains("route_integrity_status")
            .contains("LEGACY_UNVERIFIED")
            .contains("chk_agent_workspace_unverified_route_not_executed")
            .contains("route_status NOT IN ('RUNNING', 'COMPLETED') OR route_integrity_status = 'VERIFIED'")
            .contains("trg_sync_agent_workspace_route_definition_metadata");
    }

    private String resource(String path) throws IOException {
        try (InputStream input = getClass().getResourceAsStream(path)) {
            assertThat(input).as("resource %s", path).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
