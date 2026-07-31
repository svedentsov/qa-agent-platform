package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushCorrectedRunMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V485__Create_push_corrected_run_inputs.sql"
    );
    private static final Path AUDIT_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V486__Register_push_corrected_run_audit.sql"
    );

    @Test
    void storesImmutableSelectionAndChildOwnedArtifactBinding()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("CREATE TABLE push_corrected_run_inputs")
                .contains("child_run_id UUID PRIMARY KEY")
                .contains("source_row_id UUID NOT NULL")
                .contains("selected_row_evaluation_id UUID NOT NULL")
                .contains("content_revision_id UUID NOT NULL")
                .contains("child_content_artifact_id UUID NOT NULL")
                .contains("child_content_artifact_locator TEXT NOT NULL")
                .contains("child_content_artifact_sha256 VARCHAR(64) NOT NULL")
                .contains("selected_content_hash VARCHAR(64) NOT NULL")
                .contains("correction_retention_deadline TIMESTAMPTZ NOT NULL")
                .contains("expected_parent_decision_version BIGINT NOT NULL")
                .contains("request_fingerprint VARCHAR(64) NOT NULL")
                .contains("reason_fingerprint VARCHAR(64) NOT NULL")
                .contains("trg_push_corrected_run_inputs_immutable")
                .contains("reject_pushquality_append_only_mutation()")
                .doesNotContain("reason TEXT")
                .doesNotContain("idempotency_key");
    }

    @Test
    void triggerRequiresExactCompletedEditedIndividualRevision()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("child_run_type IS DISTINCT FROM 'ROW_CORRECTION'")
                .contains("selected_evaluation_trigger IS DISTINCT FROM "
                        + "'EDITED_CONTENT'")
                .contains("selected_evaluation_status IS DISTINCT FROM "
                        + "'COMPLETED'")
                .contains("selected_evaluation_contributes IS DISTINCT "
                        + "FROM FALSE")
                .contains("selected_content_visibility IS DISTINCT FROM "
                        + "'AVAILABLE'")
                .contains("NEW.correction_retention_deadline IS DISTINCT "
                        + "FROM LEAST(")
                .contains("NEW.created_at + INTERVAL '30 minutes'")
                .contains("'pushquality://projects/'")
                .contains("NEW.child_content_artifact_id::text");
    }

    @Test
    void auditMigrationAdmitsOnlyTheExactCorrectedRunCoordinate()
            throws Exception {
        String ddl = Files.readString(AUDIT_MIGRATION);

        assertThat(ddl)
                .contains("ck_audit_source_expectation_contract")
                .contains("ck_audit_runtime_receipt_contract")
                .contains("producer_id = 'pushquality-boundary'")
                .contains("expected_event_type =")
                .contains("'pushquality.corrected_run.admitted'")
                .contains("source_system = 'pushquality'")
                .contains("source_record_type = "
                        + "'push_corrected_run_input'")
                .contains(":CORRECTED_RUN_ADMITTED$")
                .contains("source_sequence = 0");
    }
}
