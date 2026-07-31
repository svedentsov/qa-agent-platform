package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushAgentOpsPublicationMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V491__Create_push_agentops_publication_outbox.sql"
    );

    @Test
    void outboxIsBatchOnlyIdempotentAndPrivacyMinimal()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("UNIQUE (run_id)")
                .contains("'COMPLETED_BATCH_SCORECARD'")
                .contains("source_status IS DISTINCT FROM 'COMPLETED'")
                .contains("source_decision_version < 1")
                .contains("metadata_expires_at")
                .contains("REVOKE ALL ON TABLE")
                .contains("individual row revisions never enter")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT")
                .doesNotContain("user_id")
                .doesNotContain("recipient_id")
                .doesNotContain("content_json");
    }
}
