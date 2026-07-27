package com.svedentsov.qa.orchestration.runtime.evidence;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeTmsSourceSnapshotMigrationContractTest {

    @Test
    void migrationPinsCanonicalBytesAndMakesSnapshotsAppendOnly() throws IOException {
        String sql = resource("/db/migration/V459__Create_tms_source_snapshots.sql");

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS agent_tms_source_snapshots")
                .contains("REFERENCES agent_source_versions(source_id, version_id)")
                .contains("content_hash = encode(")
                .contains("digest(convert_to(canonical_payload, 'UTF8'), 'sha256')")
                .contains("BEFORE UPDATE OR DELETE ON agent_tms_source_snapshots")
                .contains("GRANT SELECT, INSERT ON TABLE agent_tms_source_snapshots TO qa_runtime")
                .doesNotContain("ON DELETE CASCADE");
    }

    @Test
    void followUpMigrationRemovesInheritedMutationPrivileges() throws IOException {
        String sql = resource(
                "/db/migration/V460__Restrict_tms_snapshot_runtime_privileges.sql"
        );

        assertThat(sql)
                .contains("REVOKE UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER")
                .contains("FROM qa_runtime")
                .contains("GRANT SELECT, INSERT")
                .contains("TO qa_runtime");
    }

    private String resource(String path) throws IOException {
        try (var stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
