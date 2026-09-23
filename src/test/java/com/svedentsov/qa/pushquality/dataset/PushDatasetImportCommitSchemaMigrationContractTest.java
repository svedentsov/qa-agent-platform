package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDatasetImportCommitSchemaMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V908__Add_atomic_dataset_import_commit_state.sql"
    );

    @Test
    void addsOnlyAtomicCommitReceiptAndCanonicalHashState() throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .contains("ADD COLUMN committed_revision BIGINT")
            .contains("ADD COLUMN input_sha256 CHAR(64)")
            .contains("ADD COLUMN oracle_sha256 CHAR(64)")
            .contains("ck_push_quality_dataset_import_row_commit_shape_v908")
            .contains("ck_push_quality_dataset_import_job_commit_shape_v908")
            .contains("status = 'COMPLETED'")
            .contains("committed_revision > base_revision")
            .doesNotContain("CREATE FUNCTION")
            .doesNotContain("CREATE TRIGGER")
            .doesNotContain("filesystem");
    }
}
