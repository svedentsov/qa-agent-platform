package com.svedentsov.qa.orchestration.runtime.source;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AcceptedTurnBindingMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V328__Create_agent_chat_branches_and_binding_guards.sql"
    );

    @Test
    void migrationPersistsServerOwnedBranchesAndValidatesUserTurnCoordinates() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
                "CREATE OR REPLACE FUNCTION agent_default_branch_id",
                "CREATE TABLE IF NOT EXISTS agent_chat_branches",
                "branch_id = agent_default_branch_id(session_id)",
                "fk_agent_session_binding_registered_branch",
                "binding turn must be an accepted USER message in the same session",
                "fork point must be an accepted USER message in the same session",
                "optimistic_version CAS",
                "CREATE TABLE IF NOT EXISTS agent_session_artifact_binding_migration_quarantine",
                "TURN_NOT_ACCEPTED_USER",
                "DUPLICATE_TRANSITIONAL_BRANCH",
                "reject_agent_session_binding_identity_mutation",
                "binding identity, coordinates, ACL snapshot and provenance are immutable"
        );
    }

    @Test
    void bindingOriginProvenanceUsesImmutableLineageInsteadOfMutableLastVersion() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
                "CREATE TABLE IF NOT EXISTS agent_session_artifact_binding_origins",
                "agent_source_legacy_version_lineage",
                "agent_source_file_upload_receipts",
                "lineage.version_id = binding_version_id",
                "receipt.version_id = binding_version_id",
                "agent session binding origins are append-only"
        );
        assertThat(sql).doesNotContain("binding_version_id IS DISTINCT FROM origin_version_id");
    }
}
