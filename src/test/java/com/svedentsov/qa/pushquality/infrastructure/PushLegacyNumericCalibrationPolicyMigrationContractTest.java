package com.svedentsov.qa.pushquality.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("push-quality-migration-contract")
class PushLegacyNumericCalibrationPolicyMigrationContractTest {

    @Test
    void removesOnlyUnsupportedEditorMetadataThroughImmutableSuccessors()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V708__Remove_legacy_numeric_calibration_policy.sql"));

        assertThat(sql)
                .contains(
                        "INSIGHT_TITLE_DESCRIPTION_ALIGNMENT",
                        "TOV_PERSONALIZATION_CONFIDENCE",
                        "TOV_PERSONALIZATION_GROUNDING",
                        "TOV_SENSITIVE_INFERENCE_DISCLOSURE",
                        "source.content_json #- '{numericRubric,calibrationPolicy}'",
                        "version.compiled_prompt <> source.compiled_prompt",
                        "version.prompt_digest <> source.prompt_digest",
                        "version.content_json ? 'sourceTrace'")
                .containsSubsequence(
                        "INSERT INTO push_evaluator_template_versions",
                        "UPDATE push_evaluator_template_definitions")
                .doesNotContain(
                        "UPDATE push_evaluator_template_versions",
                        "DELETE FROM",
                        "TRUNCATE TABLE");
    }
}
