package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorPinnedSnapshotMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V545__Allow_evaluator_pinned_profile_snapshots.sql"
    );

    @Test
    void acceptsOnlyExplicitSnapshotsWithCompleteEvaluatorVersionPins()
            throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql)
                .contains("push-profile-v3-publication-snapshot-v1")
                .contains("push-profile-v3-publication-snapshot-v2")
                .contains("push-profile-v3-publication-snapshot-v3")
                .contains("push-profile-builder-form-v3.1")
                .contains("jsonb_array_length")
                .contains("resolvedEvaluators[*]")
                .contains("versionBinding")
                .contains("NOT VALID")
                .contains("VALIDATE CONSTRAINT")
                .doesNotContain("UPDATE push_profile_v3_publication_snapshots")
                .doesNotContain("DELETE FROM push_profile_v3_publication_snapshots");
    }
}
