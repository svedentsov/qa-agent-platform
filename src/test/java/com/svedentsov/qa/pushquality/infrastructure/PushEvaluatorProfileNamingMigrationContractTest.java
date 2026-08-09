package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorProfileNamingMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V577__Remove_internal_v4_evaluator_profile_names.sql"
    );

    @Test
    void renamesLiveTablesAndNormalizesAllAuditMarkersToV1()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "SET audit_api_version = 'V1'",
                "WHERE audit_api_version IN ('V3', 'V4')",
                "CHECK (audit_api_version = 'V1')",
                "RENAME TO push_evaluator_profile_publications",
                "RENAME TO push_evaluator_profile_runtime_materializations",
                "RENAME TO push_evaluator_profile_default_events"
        );
    }

    @Test
    void removesTheOldSnapshotKeyAndOldPublicationMarker()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "'{profileRuntime,evaluatorPublication}'",
                "'{profileRuntime,evaluatorV4Publication}'",
                "#- '{profileRuntime,evaluatorV4Publication}'",
                "SET publication_version = 'push-evaluator-profile-v1-publication-v1'",
                "WHERE publication_version = 'push-evaluator-profile-v4-publication-v1'"
        );
    }

    @Test
    void assertsThatNoLiveDatabaseObjectKeepsTheGenerationName()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "assert_internal_v4_names_removed",
                "lower(relation.relname) LIKE '%v4%'",
                "lower(conname) LIKE '%v4%'"
        );
    }
}
