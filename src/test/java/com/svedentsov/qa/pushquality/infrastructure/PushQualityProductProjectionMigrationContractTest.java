package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityProductProjectionMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V504__Create_push_quality_product_projections.sql"
    );

    @Test
    void definesVersionedFailClosedProductRunAndRowPolicies()
            throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("CREATE VIEW push_quality_product_runs_v1")
                .contains("WITH (security_invoker = true)")
                .contains("statement_timestamp() AS observed_at")
                .contains("WHERE run.deleted_at IS NULL")
                .contains("AS effective_source_state")
                .contains("CREATE FUNCTION "
                        + "push_quality_product_row_snapshots_v1(")
                .contains("p_review_cutoff TIMESTAMPTZ DEFAULT NULL")
                .contains("decision.created_at <= p_review_cutoff")
                .contains("SECURITY INVOKER")
                .contains("REVOKE ALL ON TABLE "
                        + "push_quality_product_runs_v1 FROM PUBLIC")
                .contains("REVOKE ALL ON TABLE "
                        + "push_quality_product_runs_v1 FROM qa_runtime")
                .contains("GRANT SELECT ON TABLE "
                        + "push_quality_product_runs_v1 TO qa_runtime")
                .doesNotContain("clock_timestamp()");
    }
}
