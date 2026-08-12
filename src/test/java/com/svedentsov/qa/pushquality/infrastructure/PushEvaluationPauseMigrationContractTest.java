package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluationPauseMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V592__Add_resumable_push_evaluation_pause.sql"
    );

    @Test
    void pauseIsDurableFencedAndKeepsTheExistingCheckpoint() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("ADD COLUMN pause_requested_at TIMESTAMPTZ")
            .contains("'QUEUED', 'CLAIMED', 'RETRY_WAIT', 'PAUSED'")
            .contains("status = 'PAUSED' AND pause_requested_at IS NOT NULL")
            .contains("status = 'CLAIMED'")
            .contains("lease_owner IS NOT NULL")
            .contains("status <> 'CLAIMED'")
            .contains("lease_owner IS NULL")
            .doesNotContain("checkpoint_row_number = 0")
            .doesNotContain("DELETE FROM push_evaluation_jobs")
            .doesNotContain("UPDATE push_evaluation_runs\n   SET status");
    }
}
