package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorResidualCalibrationMigrationContractTest {

    @Test
    void publishesImmutableResidualCalibrationSuccessors() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V721__Calibrate_residual_evaluator_boundaries.sql"
        ));

        assertThat(sql)
            .contains("actual_count NOT IN (6, 8)")
            .contains("INSIGHT_RUSSIAN_AGREEMENT")
            .contains("INSIGHT_RUSSIAN_COLLOCATION")
            .contains("INSIGHT_RUSSIAN_GOVERNMENT")
            .contains("TOV_PERSONALIZATION_CONFIDENCE")
            .contains("TOV_INCLUSIVE_LANGUAGE")
            .contains("TOV_INSIGHT_UTILIZATION")
            .contains("TOV_SENSITIVE_BODY_ETHICS")
            .contains("TOV_SENSITIVE_INFERENCE_DISCLOSURE")
            .contains("что указывает на интерес")
            .contains("лечебно-столовая минеральная вода")
            .contains("в 2 заказах")
            .contains("запрещено писать, что формулировка подтверждается")
            .contains("Товары для женщин")
            .contains("Не требуйте раскрывать дополнительные данные")
            .contains("презервативы")
            .contains("Переезд в Москву")
            .contains("score — последнее поле")
            .contains("octet_length(convert_to(")
            .contains(") + 9 > 16384")
            .contains("version_number + 1")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("UPDATE push_evaluator_template_versions");
    }
}
