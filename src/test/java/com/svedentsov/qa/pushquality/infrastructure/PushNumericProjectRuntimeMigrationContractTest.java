package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushNumericProjectRuntimeMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V600__Allow_numeric_project_evaluator_runtime.sql"
    );

    @Test
    void keepsHistoricalV1AndAllowsOnlyAnchoredLlmNumericV2() throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
            "push-configurable-evaluator-runtime-v1",
            "configurable-evaluator-v1",
            "push-configurable-evaluator-runtime-v2",
            "configurable-evaluator-score-v2",
            "push-evaluator-score-scale-v1",
            "HIGHER_IS_BETTER",
            "jsonb_array_length",
            "= 'LLM'",
            "= 'MARK_FAILED'"
        ).doesNotContain(
            "UPDATE push_evaluator_prompt_versions",
            "DELETE FROM push_evaluator_prompt_versions"
        );
    }
}
