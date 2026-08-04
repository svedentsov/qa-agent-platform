package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushToneOfVoiceContextMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V526__Create_tone_of_voice_context_snapshots.sql"
    );

    @Test
    void migrationKeepsRunAndRowContextProjectScopedAndImmutable()
            throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql)
                .contains("push_tone_of_voice_run_contexts")
                .contains("push_tone_of_voice_row_contexts")
                .contains("FOREIGN KEY (project_id, run_id)")
                .contains("FOREIGN KEY (project_id, run_id, row_id)")
                .contains("REFERENCES push_evaluation_rows(project_id, run_id, id)")
                .contains("BEFORE UPDATE OR DELETE")
                .contains("Tone of Voice context snapshots are immutable")
                .contains("REVOKE ALL")
                .contains("GRANT SELECT, INSERT");
    }

    @Test
    void migrationRequiresExactSchemaBindingAndNineRunFacts()
            throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql)
                .contains("push-tone-of-voice-context-v1")
                .contains("payload_json ->> 'projectId' = project_id::TEXT")
                .contains("payload_json ->> 'runId' = run_id::TEXT")
                .contains("payload_json ->> 'snapshotDigest' = snapshot_digest")
                .contains("payload_json -> 'localeProvenance'")
                .contains("{localeProvenance,sourceDigest}")
                .contains("payload_json ->> 'createdBy' = created_by")
                .contains("jsonb_array_length(payload_json -> 'facts') = 9")
                .contains("snapshot_digest ~ '^[0-9a-f]{64}$'");
    }
}
