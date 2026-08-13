package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushModeAwareNumericScaleMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V601__Allow_mode_aware_numeric_evaluator_scales.sql"
    );

    @Test
    void keepsHistoricalScalesAndSeparatesBinaryFromContinuousV2()
        throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
            "push-evaluator-score-scale-v1",
            "push-evaluator-score-scale-v2",
            "IN ('BINARY', 'CONTINUOUS')",
            "= '[0, 1]'::jsonb",
            "= '[]'::jsonb",
            "jsonb_array_length",
            "configurable-evaluator-score-v2"
        ).doesNotContain(
            "UPDATE push_evaluator_prompt_versions",
            "DELETE FROM push_evaluator_prompt_versions"
        );
    }
}
