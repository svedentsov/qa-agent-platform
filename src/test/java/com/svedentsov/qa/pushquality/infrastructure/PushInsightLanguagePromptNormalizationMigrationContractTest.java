package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushInsightLanguagePromptNormalizationMigrationContractTest {

    @Test
    void publishesByteExactCalibratedPromptSuccessors() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V698__Normalize_insight_language_prompt_bytes.sql"
        ));

        assertThat(sql)
            .contains(
                "btrim(version.compiled_prompt) AS normalized_prompt",
                "version_number <> 1",
                "version.version_number <> 2",
                "rendererConfiguration,promptTemplate",
                "SAMOKAT-20260827-INSIGHT-LANGUAGE-OWNER-CALIBRATION-165",
                "Insight language prompt normalization failed V698 checks"
            )
            .doesNotContain(
                "DELETE FROM push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_definitions",
                "TRUNCATE TABLE"
            );
    }
}
