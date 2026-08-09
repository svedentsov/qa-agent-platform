package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushExplicitEvaluatorSelectionMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V541__Allow_explicit_push_evaluator_selection_"
                    + "snapshots.sql"
    );

    @Test
    void keepsV1ReadableAndAddsValidatedV2ResolvedEvaluatorContract()
            throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql).contains(
                "DROP CONSTRAINT chk_push_profile_v3_snapshot_versions",
                "push-profile-v3-publication-snapshot-v1",
                "push-profile-builder-form-v3",
                "push-profile-v3-publication-snapshot-v2",
                "push-profile-builder-form-v3.1",
                "publication_snapshot_json -> 'resolvedEvaluators'",
                "jsonb_typeof",
                "NOT VALID",
                "VALIDATE CONSTRAINT chk_push_profile_v3_snapshot_versions"
        );
        assertThat(sql.toUpperCase()).doesNotContain(
                "UPDATE PUSH_PROFILE_V3_PUBLICATION_SNAPSHOTS",
                "DELETE FROM PUSH_PROFILE_V3_PUBLICATION_SNAPSHOTS",
                "TRUNCATE PUSH_PROFILE_V3_PUBLICATION_SNAPSHOTS"
        );
    }
}
