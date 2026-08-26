package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushAnnotationScreeningV754MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V754__Materialize_server_owned_annotation_screening_revisions.sql"
    );

    @Test
    void screeningIsAnInternalPurposeAcrossDatasetExecutionTables()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("ck_push_quality_dataset_purpose")
            .contains("ck_push_quality_dataset_revision_values")
            .contains("ck_push_quality_dataset_test_run_shape")
            .contains("ck_push_quality_dataset_run_purpose")
            .contains("'PRODUCTION_MONITORING', 'SCREENING'")
            .contains("SCREENING is a private")
            .doesNotContain("GRANT")
            .doesNotContain("push_title")
            .doesNotContain("push_body")
            .doesNotContain("encrypted_artifact_locator");
    }
}
