package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSemanticCalibrationRegistryMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V488__Create_push_semantic_calibration_registry.sql"
    );

    @Test
    void storesExactTaskProfileAndNinetyDayImmutableReport() throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("CREATE TABLE push_semantic_calibration_reports")
                .contains("model_fingerprint CHAR(64)")
                .contains("semantic_task_type VARCHAR(48)")
                .contains("rubric_version VARCHAR(80)")
                .contains("taxonomy_version VARCHAR(80)")
                .contains("repeat_count = 3")
                .contains("expires_at = evaluated_at + INTERVAL '90 days'")
                .contains("AUTOMATIC_GATE_ELIGIBLE")
                .contains("ADVISORY_ONLY")
                .contains("calibrated_reliability NUMERIC(7, 6)")
                .contains("report_json JSONB")
                .contains("trg_push_semantic_calibration_report_immutable")
                .contains("reject_pushquality_append_only_mutation()");
    }

    @Test
    void registryIsPrivateBoundedMetadataWithoutSemanticContent()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("REVOKE ALL ON TABLE")
                .contains("GRANT SELECT, INSERT")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT")
                .doesNotContain("user_id")
                .doesNotContain("prompt TEXT")
                .doesNotContain("response TEXT")
                .doesNotContain("chain_of_thought");
    }
}
