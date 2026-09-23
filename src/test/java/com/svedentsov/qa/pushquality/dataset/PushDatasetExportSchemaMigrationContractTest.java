package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDatasetExportSchemaMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V909__Add_dataset_export_query_and_visibility_contract.sql"
    );

    @Test
    void addsDurableExactQueryAndVisibilityStateWithoutAnExecutionWorker()
        throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .contains(
                "ADD COLUMN export_contract_version VARCHAR(120)",
                "ADD COLUMN oracle_profile VARCHAR(16)",
                "ADD COLUMN query_spec JSONB",
                "ADD COLUMN manifest_sha256 CHAR(64)",
                "ck_push_quality_dataset_export_job_contract_v909",
                "oracle_profile IN ('REDACTED', 'PRIVILEGED')",
                "jsonb_typeof(query_spec) = 'object'",
                "status <> 'COMPLETED'",
                "manifest_sha256 IS NOT NULL"
            )
            .doesNotContain(
                "CREATE FUNCTION",
                "CREATE TRIGGER",
                "pg_read_file",
                "COPY "
            );
    }
}
