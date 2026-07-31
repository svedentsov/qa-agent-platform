package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushCorrectedRunReviewSnapshotMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V487__Snapshot_corrected_run_parent_reviews.sql"
    );

    @Test
    void admissionAtomicallyFreezesEveryUnchangedOriginAtExactCutoff()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("CREATE TABLE push_corrected_run_review_snapshots")
                .contains("PRIMARY KEY (child_run_id, origin_row_id)")
                .contains("('PASS', 'WARN', 'REVIEW', 'BLOCK')")
                .contains("AFTER INSERT ON push_corrected_run_inputs")
                .contains("parent_decision_version IS DISTINCT FROM")
                .contains("NEW.expected_parent_decision_version")
                .contains("child_review_cutoff IS DISTINCT FROM NEW.created_at")
                .contains("decision.created_at <= child_review_cutoff")
                .contains("parent_row.origin_row_id <> NEW.origin_row_id")
                .contains("expected_snapshot_count := parent_total_rows - 1")
                .contains("corrected run review snapshot is incomplete");
    }

    @Test
    void snapshotIsImmutableBoundedMetadataWithoutPrivateContent()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("trg_push_corrected_run_review_snapshot_immutable")
                .contains("reject_pushquality_append_only_mutation()")
                .contains("REVOKE ALL ON TABLE")
                .contains("GRANT SELECT")
                .doesNotContain("user_id_hmac")
                .doesNotContain("encrypted_artifact_locator")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT");
    }
}
