package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushGapOwnerCalibrationMigrationContractTest {

    @Test
    void publishesCalibratedRussianExactEvidenceContinuousSuccessors()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V701__Calibrate_samokat_gap_owner_prompts.sql"
        ));

        assertThat(sql)
            .contains(
                "TOV_INSIGHT_UTILIZATION",
                "TOV_PRODUCT_SCENARIO_FIT",
                "ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ",
                "score=1 запрещён",
                "score=0,63",
                "пустой evidence при score<1 запрещён",
                "score=0,15",
                "SAMOKAT-20260827-GAP-OWNER-3X-CALIBRATION-V2",
                "version_number + 1",
                "Samokat gap owner calibration failed V701 checks"
            )
            .containsSubsequence(
                "INSERT INTO push_evaluator_template_versions",
                "UPDATE push_evaluator_template_definitions"
            )
            .doesNotContain(
                "DELETE FROM",
                "TRUNCATE TABLE",
                "CAMPAIGN_CONTEXT",
                "CAMPAIGN_TYPE",
                "LOCALE",
                "PLATFORM",
                "PROVIDER"
            );

        assertThat(between(sql, "$insight_utilization_prompt_v701$"))
            .contains(
                "score=0,75*C+0,25*S",
                "начинайте его словом «Пуш»",
                "score — последнее поле"
            );
        assertThat(between(sql, "$product_scenario_fit_prompt_v701$"))
            .contains(
                "Текст справочника нельзя выдавать за цитату push",
                "пустой evidence при score<1 запрещён",
                "score — последнее поле"
            );
    }

    private static String between(String source, String delimiter) {
        int start = source.indexOf(delimiter);
        int end = source.indexOf(delimiter, start + delimiter.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return source.substring(start + delimiter.length(), end);
    }
}
