package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDatasetTemporalMutationMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V903__Enable_temporal_dataset_lifecycle_commands.sql"
    );
    private static final Path REVIEW_REASON_MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V904__Add_dataset_review_reason_codes.sql"
    );
    private static final Path REVIEW_AUDIT_MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V905__Register_dataset_review_audit_receipts.sql"
    );
    private static final Path READY_MANIFEST_AUDIT_MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V906__Register_dataset_ready_manifest_audit_receipt.sql"
    );

    @Test
    void enablesTombstoneLifecycleAndProtectsImmutablePayloadColumns() throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .contains("'ACTIVE', 'ARCHIVED', 'DELETED'")
            .contains("guard_push_quality_dataset_temporal_closure_v903")
            .contains("guard_push_quality_dataset_item_temporal_closure_v903")
            .contains("to_jsonb(NEW) - 'valid_to_revision'")
            .contains("Temporal dataset versions are append-only")
            .contains("Temporal dataset item versions are append-only")
            .contains("GRANT SELECT, INSERT, UPDATE ON TABLE");
    }

    @Test
    void storesOnlyBoundedMachineSafeReviewAndAdjudicationReasonCodes()
            throws Exception {
        String migration = Files.readString(REVIEW_REASON_MIGRATION);

        assertThat(migration)
            .contains("review_reason_code VARCHAR(120)")
            .contains("adjudication_reason_code VARCHAR(120)")
            .contains("ck_push_quality_dataset_item_review_reason_code_v904")
            .contains("ck_push_quality_dataset_item_adjudication_reason_code_v904")
            .contains("^[A-Z][A-Z0-9_]{0,119}$")
            .contains("never a free-text payload or oracle");
    }

    @Test
    void registersOnlyDeterministicReviewAuditReceiptCoordinates()
            throws Exception {
        String migration = Files.readString(REVIEW_AUDIT_MIGRATION);

        assertThat(migration)
            .contains("pushquality.dataset.item.labeled")
            .contains("pushquality.dataset.item.reviewed")
            .contains("pushquality.dataset.item.adjudicated")
            .contains("DATASET_ITEM_LABELED")
            .contains("DATASET_ITEM_REVIEWED")
            .contains("DATASET_ITEM_ADJUDICATED")
            .contains("ck_audit_runtime_receipt_contract")
            .contains("ck_audit_source_expectation_contract")
            .contains("No dataset input, oracle, review narrative");
    }

    @Test
    void registersOnlyOneSafeImmutableReadyManifestAuditReceipt()
            throws Exception {
        String migration = Files.readString(READY_MANIFEST_AUDIT_MIGRATION);

        assertThat(migration)
            .contains("pushquality.dataset.ready.published")
            .contains("push_dataset_manifest")
            .contains("DATASET_READY_PUBLISHED")
            .contains("ck_audit_runtime_receipt_contract")
            .contains("ck_audit_source_expectation_contract")
            .contains("no input, oracle, review narrative, trace or model payload");
    }
}
