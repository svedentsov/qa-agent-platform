package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushCrmNumberExceptionRetirementMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V673__Retire_crm_number_exception_row_score.sql"
    );

    @Test
    void archivesPolicyOnlyScoreAndPreventsReactivationWithoutRewritingHistory()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("TOV_CRM_NUMBER_EXCEPTION")
            .contains("SET lifecycle_state = 'ARCHIVED'")
            .contains("chk_push_evaluator_crm_number_exception_not_active")
            .contains("OR lifecycle_state <> 'ACTIVE'")
            .contains("current_version_id IS NOT NULL")
            .contains("production_version_id IS NOT NULL")
            .contains("DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .contains("ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE");
    }
}
