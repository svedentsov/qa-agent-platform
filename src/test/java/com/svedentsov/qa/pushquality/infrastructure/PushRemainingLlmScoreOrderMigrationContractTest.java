package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRemainingLlmScoreOrderMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V681__Normalize_remaining_llm_score_field_order.sql"
    );

    @Test
    void normalizesEveryRemainingLlmPromptToReasonEvidenceScore() throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("TOV_PERSONALIZATION_CONFIDENCE")
            .contains("TOV_SENSITIVE_INFERENCE_DISCLOSURE")
            .contains("reason, затем выберите evidence")
            .contains("score должно быть последним")
            .contains("'{rendererConfiguration,promptTemplate}'")
            .contains("'{numericRubric,procedure}'")
            .contains("version.compiled_prompt LIKE '%{\"score\":1,\"reason\"%'")
            .contains("'{output,scoreScale,mode}' <> 'CONTINUOUS'");
    }
}
