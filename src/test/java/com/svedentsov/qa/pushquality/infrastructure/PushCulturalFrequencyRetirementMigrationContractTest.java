package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushCulturalFrequencyRetirementMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V636__Keep_cultural_frequency_out_of_row_scoring.sql"
    );

    @Test
    void retiresAndPreventsReactivationWithoutChangingHistory() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("TOV_CULTURAL_REFERENCE_FREQUENCY")
            .contains("SET lifecycle_state = 'DRAFT'")
            .contains("chk_push_evaluator_cultural_frequency_not_active")
            .contains("OR lifecycle_state <> 'ACTIVE'")
            .contains("DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .contains("ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE");
    }
}
