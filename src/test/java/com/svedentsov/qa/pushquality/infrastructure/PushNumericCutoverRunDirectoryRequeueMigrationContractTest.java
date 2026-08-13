package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushNumericCutoverRunDirectoryRequeueMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V607__Requeue_numeric_cutover_run_directories.sql"
    );

    @Test
    void requeuesOnlyExactV606RunDirectoriesAndChecksTheCount() throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql)
            .contains("manifest.migration_version = 'V606'")
            .contains("artifact.artifact_kind = 'RUN_DIRECTORY'")
            .contains("artifact.deletion_state = 'DELETED'")
            .contains("SET deletion_state = 'PENDING'")
            .contains("deleted_at = NULL")
            .contains("historical_runs_deleted")
            .contains("pending_count <> expected_count")
            .doesNotContain("PROMPT_ARTIFACT")
            .doesNotContain("DELETE FROM");
    }
}
