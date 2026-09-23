package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDatasetImportValidationSchemaMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V907__Add_dataset_import_validation_report_storage.sql"
    );

    @Test
    void retainsOnlyPostgresqlStagingFactsAndProtectedSafeReports()
        throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .contains("ADD COLUMN item_key VARCHAR(160)")
            .contains("ADD COLUMN failure_path VARCHAR(240)")
            .contains(
                "CREATE TABLE push_quality_dataset_import_failure_reports"
            )
            .contains("UNIQUE (import_job_id)")
            .contains("payload BYTEA NOT NULL")
            .contains("expires_at <= created_at + INTERVAL '24 hours'")
            .contains("no filesystem copy")
            .doesNotContain("CREATE FUNCTION")
            .doesNotContain("CREATE TRIGGER");
    }
}
