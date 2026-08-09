package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorPinnedInheritedSnapshotMigrationContractTest {

    private static final Path SNAPSHOT_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V547__Allow_evaluator_pinned_inherited_profile_snapshots.sql"
    );
    private static final Path LIFECYCLE_GUARD_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V548__Guard_archived_push_evaluator_profile_bindings.sql"
    );

    @Test
    void allowsOnlyCompleteInheritedPinsAndGuardsArchivePublishRace()
            throws Exception {
        String snapshotSql = Files.readString(
                SNAPSHOT_MIGRATION,
                StandardCharsets.UTF_8
        );
        String guardSql = Files.readString(
                LIFECYCLE_GUARD_MIGRATION,
                StandardCharsets.UTF_8
        );

        assertThat(snapshotSql)
                .contains("push-profile-v3-publication-snapshot-v4")
                .contains("push-profile-builder-form-v3")
                .contains("jsonb_array_length")
                .contains("resolvedEvaluators[*]")
                .contains("versionBinding")
                .contains("NOT VALID")
                .contains("VALIDATE CONSTRAINT")
                .doesNotContain("UPDATE push_profile_v3_publication_snapshots")
                .doesNotContain("DELETE FROM push_profile_v3_publication_snapshots");
        assertThat(guardSql)
                .contains("guard_push_profile_v3_evaluator_lifecycle")
                .contains("push-profile-v3-publication-snapshot-v3")
                .contains("push-profile-v3-publication-snapshot-v4")
                .contains("push_evaluator_definitions")
                .contains("ARCHIVED")
                .contains("FOR SHARE OF definition")
                .contains("BEFORE INSERT")
                .doesNotContain("UPDATE push_profile_v3_publication_snapshots")
                .doesNotContain("DELETE FROM push_profile_v3_publication_snapshots");
    }
}
