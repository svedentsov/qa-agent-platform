package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushContentAgentOpsModelMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V489__Create_push_content_agentops_model.sql"
    );

    @Test
    void createsPublishedPushContentModelWithCanonicalMetric()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("'push-content-v1'")
                .contains("'push_content_canonical_score'")
                .contains("'published'")
                .contains("100.000")
                .contains("\"publication\":\"completed_batch_only\"")
                .contains("\"individualRevisionPublication\":false")
                .contains("is_active = FALSE")
                .contains("ON CONFLICT (model_id, version)")
                .contains("ON CONFLICT (model_version_id, metric_id)");
    }

    @Test
    void declaresPushQualityAsTheOnlyScoreAndVerdictAuthority()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("\"mode\":\"precomputed\"")
                .contains("\"scoreSource\":\"push_evaluation_runs.total_score\"")
                .contains("\"verdictSource\":\"push_evaluation_runs.verdict\"")
                .contains("\"recalculationAllowed\":false")
                .contains("'canonical_passthrough'")
                .doesNotContain("raw user")
                .doesNotContain("push text")
                .doesNotContain("recipient_id");
    }
}
