package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushNumericScoreFormulaMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V595__Create_numeric_evaluator_score_formula_storage.sql"
    );

    @Test
    void addsGeneratedImmutableFormulaLineageWithoutRewritingHistory()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("ALTER TABLE push_profile_publication_snapshots")
            .contains("score_formula_schema_version VARCHAR(80)")
            .contains("scoreFormula,definition,schemaVersion")
            .contains("score_formula_digest VARCHAR(64)")
            .contains("push-profile-score-formula-v2")
            .contains("push-profile-score-formula-snapshot-v1")
            .contains("push-weighted-group-score-v1")
            .contains("ALTER TABLE push_evaluation_runs")
            .contains("push-audit-score-formula-result-v1")
            .contains("score_formula_result_json JSONB")
            .contains("idx_push_audit_score_formula")
            .contains("ALTER TABLE push_row_evaluations")
            .contains("score_formula_result_json JSONB")
            .contains("display_metrics_json -> 'scoreFormulaResult'")
            .contains("push-row-score-formula-result-v1")
            .contains("BETWEEN 0 AND 1")
            .contains("idx_push_row_score_formula_run")
            .doesNotContain("UPDATE push_profile_publication_snapshots")
            .doesNotContain("UPDATE push_evaluation_runs")
            .doesNotContain("UPDATE push_row_evaluations")
            .doesNotContain("configurable-evaluator-v1 =")
            .doesNotContain("COMPLIANT")
            .doesNotContain("VIOLATION");
    }
}
