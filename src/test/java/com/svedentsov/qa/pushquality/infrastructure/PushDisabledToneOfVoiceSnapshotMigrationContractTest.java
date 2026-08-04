package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDisabledToneOfVoiceSnapshotMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V572__Allow_empty_inherited_evaluator_snapshot_when_tov_disabled.sql"
    );

    @Test
    void allowsEmptyInheritedPinsOnlyForExplicitlyDisabledToneOfVoice()
            throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql)
                .contains("DROP CONSTRAINT chk_push_profile_v3_snapshot_versions")
                .contains("push-profile-v3-publication-snapshot-v4")
                .contains("jsonb_array_length")
                .contains("$.form.evaluations[*]")
                .contains("@.code == \"toneOfVoice\"")
                .contains("@.enabled == false")
                .contains("versionBinding")
                .contains("NOT VALID")
                .contains("VALIDATE CONSTRAINT chk_push_profile_v3_snapshot_versions")
                .doesNotContain("UPDATE push_profile_v3_publication_snapshots")
                .doesNotContain("DELETE FROM push_profile_v3_publication_snapshots");
    }
}
