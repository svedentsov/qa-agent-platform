package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushProfileV3PublicationMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V528__Create_push_profile_v3_publication_snapshots.sql"
    );

    @Test
    void migrationFreezesTypedRawPromptFreeV3Authority() throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql).contains(
                "CREATE TABLE push_profile_v3_publication_snapshots",
                "PRIMARY KEY (project_id, profile_id)",
                "push-profile-v3-publication-snapshot-v1",
                "push-profile-builder-form-v3",
                "push-evaluation-profile-v3",
                "publication_snapshot_json JSONB NOT NULL",
                "publication_snapshot_json ->> 'snapshotFingerprint'",
                "BEFORE UPDATE OR DELETE",
                "reject_pushquality_append_only_mutation()",
                "REVOKE ALL",
                "GRANT SELECT, INSERT"
        );
        assertThat(sql).contains(
                "form_fingerprint ~ '^[0-9a-f]{64}$'",
                "snapshot_fingerprint ~ '^[0-9a-f]{64}$'",
                "policy_digest ~ '^[0-9a-f]{64}$'",
                "score_definition_digest ~ '^[0-9a-f]{64}$'"
        );
        assertThat(sql.toLowerCase()).doesNotContain(
                "raw_prompt",
                "system_prompt",
                "user_prompt",
                "instruction_text"
        );
    }
}
